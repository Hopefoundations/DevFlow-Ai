package com.devflow.ai.provider;

import com.devflow.apiclient.execution.SafeDnsResolver;
import com.devflow.config.DevFlowProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Adapter for any OpenAI-compatible Chat Completions API (OpenAI, Azure OpenAI proxies, Groq,
 * OpenRouter, Together, local servers such as Ollama/LM Studio, ...). The base URL is
 * user-configurable, so connections go through the same SSRF-safe DNS resolver as the API Workspace.
 */
@Component
public class OpenAiCompatibleLlmProvider implements LlmProvider {

    private final RestClient rest;
    private final ObjectMapper objectMapper;

    public OpenAiCompatibleLlmProvider(DevFlowProperties properties, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        var cm = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(new SafeDnsResolver(properties.httpClient().allowPrivateNetworks()))
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofSeconds(10))
                        .setSocketTimeout(Timeout.of(properties.ai().timeout()))
                        .build())
                .build();
        var httpClient = HttpClients.custom()
                .setConnectionManager(cm)
                .setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(Timeout.of(properties.ai().timeout())).build())
                .disableRedirectHandling()
                .disableCookieManagement()
                .build();
        this.rest = RestClient.builder().requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient)).build();
    }

    @Override
    public ProviderType type() {
        return ProviderType.OPENAI_COMPATIBLE;
    }

    @Override
    public LlmResult complete(LlmRequest request, ProviderSettings settings) {
        if (settings.baseUrl() == null || settings.baseUrl().isBlank()) {
            throw new LlmException(LlmException.Kind.BAD_REQUEST, "A base URL is required for OpenAI-compatible providers");
        }
        if (settings.model() == null || settings.model().isBlank()) {
            throw new LlmException(LlmException.Kind.BAD_REQUEST, "A model name is required for OpenAI-compatible providers");
        }
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", settings.model());
        body.put("max_tokens", request.maxTokens());
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", request.systemPrompt());
        for (LlmMessage m : request.messages()) {
            messages.addObject().put("role", "assistant".equals(m.role()) ? "assistant" : "user").put("content", m.content());
        }
        String url = settings.baseUrl().replaceAll("/+$", "") + "/chat/completions";

        JsonNode resp;
        try {
            resp = rest.post().uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + settings.apiKey())
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int code = e.getStatusCode().value();
            if (code == 401 || code == 403) {
                throw new LlmException(LlmException.Kind.AUTH, "The AI provider rejected the API key");
            }
            if (code == 429) {
                throw new LlmException(LlmException.Kind.RATE_LIMIT, "The AI provider's rate limit was reached");
            }
            if (code == 400 || code == 404 || code == 422) {
                throw new LlmException(LlmException.Kind.BAD_REQUEST, "The AI provider rejected the request (HTTP " + code
                        + "); check the base URL and model name");
            }
            throw new LlmException(LlmException.Kind.UNAVAILABLE, "The AI provider returned HTTP " + code);
        } catch (ResourceAccessException e) {
            throw new LlmException(LlmException.Kind.UNAVAILABLE,
                    "Could not reach the AI provider (network error, timeout, or blocked private address)");
        }
        JsonNode choice = resp == null ? null : resp.path("choices").path(0);
        if (choice == null || choice.isMissingNode()) {
            throw new LlmException(LlmException.Kind.OTHER, "The AI provider returned an unexpected response");
        }
        String finish = choice.path("finish_reason").asText(null);
        if ("content_filter".equals(finish)) {
            throw new LlmException(LlmException.Kind.REFUSAL, "The provider's content filter blocked this response.");
        }
        return new LlmResult(choice.path("message").path("content").asText(""), resp.path("model").asText(settings.model()),
                finish, resp.path("usage").path("prompt_tokens").asLong(), resp.path("usage").path("completion_tokens").asLong());
    }
}
