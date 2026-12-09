package com.devflow.ai.provider;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.InternalServerException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.devflow.common.crypto.Tokens;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Anthropic adapter built on the official anthropic-java SDK.
 *
 * <p>For models that support it, requests opt into server-side refusal fallbacks
 * ({@code fallbacks: "default"}), so a request declined by safety classifiers is retried on a
 * suitable model instead of failing. A remaining refusal is reported honestly to the user.
 */
@Component
public class AnthropicLlmProvider implements LlmProvider {

    public static final String DEFAULT_MODEL = "claude-opus-5-5";

    private static final Set<String> FALLBACK_MODELS = Set.of(
            "claude-fable-5-2", "claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5");

    /** One SDK client per (key, base URL); clients hold connection pools so they are reused. */
    private final Map<String, AnthropicClient> clients = new ConcurrentHashMap<>();

    @Override
    public ProviderType type() {
        return ProviderType.ANTHROPIC;
    }

    @Override
    public LlmResult complete(LlmRequest request, ProviderSettings settings) {
        String model = settings.model() == null || settings.model().isBlank() ? DEFAULT_MODEL : settings.model();
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(request.maxTokens())
                .system(request.systemPrompt());
        for (LlmMessage m : request.messages()) {
            if ("assistant".equals(m.role())) {
                params.addAssistantMessage(m.content());
            } else {
                params.addUserMessage(m.content());
            }
        }
        if (FALLBACK_MODELS.contains(model)) {
            params.fallbacksDefault().addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01);
        }

        BetaMessage response;
        try {
            response = client(settings).beta().messages().create(params.build());
        } catch (UnauthorizedException | PermissionDeniedException e) {
            throw new LlmException(LlmException.Kind.AUTH, "Anthropic rejected the API key (check it in Settings → AI provider)");
        } catch (RateLimitException e) {
            throw new LlmException(LlmException.Kind.RATE_LIMIT, "Anthropic rate limit reached; try again shortly");
        } catch (BadRequestException e) {
            throw new LlmException(LlmException.Kind.BAD_REQUEST, "Anthropic rejected the request (check the model name): "
                    + truncate(e.getMessage()));
        } catch (InternalServerException e) {
            throw new LlmException(LlmException.Kind.UNAVAILABLE, "Anthropic API is temporarily unavailable");
        } catch (AnthropicServiceException e) {
            throw new LlmException(LlmException.Kind.OTHER, "Anthropic API error (HTTP " + e.statusCode() + ")");
        } catch (AnthropicIoException e) {
            throw new LlmException(LlmException.Kind.UNAVAILABLE, "Could not reach the Anthropic API");
        }

        String stop = response.stopReason().map(Object::toString).orElse(null);
        if (response.stopReason().filter(BetaStopReason.REFUSAL::equals).isPresent()) {
            throw new LlmException(LlmException.Kind.REFUSAL, "The model declined to answer this request.");
        }
        String text = response.content().stream()
                .flatMap(block -> block.text().stream())
                .map(BetaTextBlock::text)
                .collect(Collectors.joining("\n"));
        return new LlmResult(text, response.model().asString(), stop,
                response.usage().inputTokens(), response.usage().outputTokens());
    }

    private AnthropicClient client(ProviderSettings settings) {
        String cacheKey = Tokens.sha256Hex(settings.apiKey() + "|" + settings.baseUrl());
        if (clients.size() > 50) {
            clients.clear();
        }
        return clients.computeIfAbsent(cacheKey, k -> {
            AnthropicOkHttpClient.Builder b = AnthropicOkHttpClient.builder()
                    .apiKey(settings.apiKey())
                    .timeout(settings.timeout())
                    .maxRetries(2);
            if (settings.baseUrl() != null && !settings.baseUrl().isBlank()) {
                b.baseUrl(settings.baseUrl());
            }
            return b.build();
        });
    }

    private static String truncate(String s) {
        return s == null ? "" : (s.length() > 200 ? s.substring(0, 200) : s);
    }
}
