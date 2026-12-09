package com.devflow.ai.service;

import com.devflow.ai.dto.AiDtos.ChatRequest;
import com.devflow.ai.dto.AiDtos.ChatResponse;
import com.devflow.ai.dto.AiDtos.HistoryMessage;
import com.devflow.ai.dto.AiDtos.Mode;
import com.devflow.ai.dto.AiDtos.Source;
import com.devflow.ai.dto.AiDtos.TestResult;
import com.devflow.ai.provider.LlmProvider;
import com.devflow.ai.provider.LlmProvider.LlmException;
import com.devflow.ai.provider.LlmProvider.LlmMessage;
import com.devflow.ai.provider.LlmProvider.LlmRequest;
import com.devflow.ai.provider.LlmProvider.LlmResult;
import com.devflow.ai.provider.LlmProvider.ProviderType;
import com.devflow.ai.service.AiConfigService.Effective;
import com.devflow.common.error.ApiException;
import com.devflow.common.ratelimit.RateLimiter;
import com.devflow.common.security.SensitiveDataRedactor;
import com.devflow.config.DevFlowProperties;
import com.devflow.monitoring.ApiExecutionLog;
import com.devflow.monitoring.MonitoringService;
import com.devflow.workspace.domain.WorkspaceRole;
import com.devflow.workspace.service.WorkspaceAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The AI Technical Assistant. Every piece of user content is passed through
 * {@link SensitiveDataRedactor} before it leaves the server, and when no provider is configured
 * a clearly-labelled rule-based fallback is returned instead of pretending AI analysis happened.
 */
@Service
public class AiAssistantService {

    private static final Logger log = LoggerFactory.getLogger(AiAssistantService.class);

    static final String FALLBACK_NOTICE = "No AI provider is configured, so this is a built-in rule-based explanation — "
            + "not AI analysis. A workspace admin can add an Anthropic or OpenAI-compatible API key in Settings.";

    private static final String BASE_PROMPT = """
            You are DevFlow AI, a senior software engineer helping developers inside the DevFlow workspace \
            (projects, tasks, an API testing tool, API monitoring and webhooks).
            Be accurate, practical and concise. Use Markdown with short sections and numbered debugging steps. \
            Prefer concrete, verifiable suggestions over generic advice and say so when you are unsure.
            Values shown as [REDACTED] were removed by DevFlow for security; never ask the user to paste secrets, \
            passwords or tokens.""";

    private static final Map<Mode, String> MODE_PROMPTS = new EnumMap<>(Mode.class);

    static {
        MODE_PROMPTS.put(Mode.GENERAL, "Answer the developer's technical question.");
        MODE_PROMPTS.put(Mode.HTTP_ERROR, "Explain the HTTP status code or error: what it means, the most likely causes in this context, and how to fix it.");
        MODE_PROMPTS.put(Mode.API_ANALYSIS, "Analyze the API request and response. Identify what went wrong (or confirm it is correct), the most likely root cause, and the exact change to make.");
        MODE_PROMPTS.put(Mode.STACK_TRACE, "Explain the stack trace: the exception, the most relevant frame in application code, the likely root cause and how to fix and prevent it.");
        MODE_PROMPTS.put(Mode.LOG_SUMMARY, "Summarize the logs: key events, errors and their frequency, patterns or anomalies, and recommended next steps.");
        MODE_PROMPTS.put(Mode.DOCS_EXPLAIN, "Explain the API documentation in plain language: purpose, authentication, key endpoints and parameters, and gotchas.");
        MODE_PROMPTS.put(Mode.GENERATE_REQUEST, "Generate example API request(s) as described. Show method, URL, headers and JSON body, plus an equivalent curl command. Use placeholders like {{apiKey}} for credentials.");
    }

    private final AiConfigService configService;
    private final Map<ProviderType, LlmProvider> providers;
    private final FallbackExplainer fallback;
    private final WorkspaceAccessService access;
    private final MonitoringService monitoring;
    private final RateLimiter rateLimiter;
    private final int maxTokens;

    public AiAssistantService(AiConfigService configService, List<LlmProvider> providers, FallbackExplainer fallback,
                              WorkspaceAccessService access, MonitoringService monitoring, RateLimiter rateLimiter,
                              DevFlowProperties properties) {
        this.configService = configService;
        this.providers = providers.stream().collect(Collectors.toMap(LlmProvider::type, Function.identity()));
        this.fallback = fallback;
        this.access = access;
        this.monitoring = monitoring;
        this.rateLimiter = rateLimiter;
        this.maxTokens = properties.ai().maxTokens();
    }

    public ChatResponse chat(UUID workspaceId, UUID userId, ChatRequest request) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        rateLimiter.check("ai:" + userId, 20, Duration.ofMinutes(1));
        Mode mode = request.mode() == null ? Mode.GENERAL : request.mode();

        String message = SensitiveDataRedactor.redactText(request.message());
        String context = request.context() == null ? null : SensitiveDataRedactor.redactText(request.context());
        boolean redacted = !message.equals(request.message())
                || (context != null && !context.equals(request.context()));

        Optional<Effective> effective = configService.effective(workspaceId);
        if (effective.isEmpty()) {
            String text = fallback.explain(message + "\n" + (context == null ? "" : context));
            return new ChatResponse(Source.FALLBACK, null, null, text, FALLBACK_NOTICE, redacted, null, null);
        }

        List<LlmMessage> messages = new ArrayList<>();
        if (request.history() != null) {
            for (HistoryMessage h : request.history()) {
                String content = SensitiveDataRedactor.redactText(h.content());
                messages.add("assistant".equals(h.role()) ? LlmMessage.assistant(content) : LlmMessage.user(content));
            }
        }
        String userContent = context == null || context.isBlank() ? message
                : message + "\n\n<context>\n" + context + "\n</context>";
        messages.add(LlmMessage.user(userContent));

        Effective e = effective.get();
        LlmProvider provider = providers.get(e.provider());
        String system = BASE_PROMPT + "\n\nTask: " + MODE_PROMPTS.get(mode);
        try {
            LlmResult result = provider.complete(new LlmRequest(system, messages, maxTokens), e.settings());
            return new ChatResponse(Source.AI, e.provider().name(), result.model(), result.text(),
                    redacted ? "Sensitive values were redacted before sending to the AI provider." : null,
                    redacted, result.inputTokens(), result.outputTokens());
        } catch (LlmException ex) {
            log.info("AI provider call failed for workspace {}: {} ({})", workspaceId, ex.getMessage(), ex.kind());
            HttpStatus status = switch (ex.kind()) {
                case RATE_LIMIT -> HttpStatus.TOO_MANY_REQUESTS;
                case REFUSAL -> HttpStatus.UNPROCESSABLE_ENTITY;
                default -> HttpStatus.BAD_GATEWAY;
            };
            throw new ApiException(status, "AI_" + ex.kind().name(), ex.getMessage());
        }
    }

    /** Builds context from a stored (already redacted) execution log and asks for an analysis. */
    public ChatResponse analyzeExecution(UUID workspaceId, UUID userId, UUID logId, String question) {
        access.require(workspaceId, userId, WorkspaceRole.MEMBER);
        ApiExecutionLog l = monitoring.load(workspaceId, logId);
        StringBuilder ctx = new StringBuilder();
        ctx.append("Request: ").append(l.getMethod()).append(' ').append(l.getUrl()).append('\n');
        l.getRequestHeaders().forEach(h -> ctx.append(h.key()).append(": ").append(h.value()).append('\n'));
        if (l.getRequestBody() != null) {
            ctx.append("\nRequest body:\n").append(limit(l.getRequestBody(), 6000)).append('\n');
        }
        ctx.append("\nResult: ").append(l.getStatusCode() == null ? "no response" : "HTTP " + l.getStatusCode())
                .append(" in ").append(l.getDurationMs()).append(" ms, ").append(l.getResponseSizeBytes()).append(" bytes\n");
        if (l.getErrorMessage() != null) {
            ctx.append("Error: ").append(l.getErrorMessage()).append('\n');
        }
        l.getResponseHeaders().forEach(h -> ctx.append(h.key()).append(": ").append(h.value()).append('\n'));
        if (l.getResponseBodyPreview() != null) {
            ctx.append("\nResponse body:\n").append(limit(l.getResponseBodyPreview(), 12000)).append('\n');
        }
        String q = question == null || question.isBlank()
                ? "Analyze this API call. Did it succeed? If not, why, and how do I fix it?" : question;
        return chat(workspaceId, userId, new ChatRequest(Mode.API_ANALYSIS, q, ctx.toString(), null));
    }

    /** Verifies the configured provider with a tiny request. */
    public TestResult testConnection(UUID workspaceId, UUID userId) {
        access.require(workspaceId, userId, WorkspaceRole.ADMIN);
        rateLimiter.check("ai-test:" + userId, 5, Duration.ofMinutes(1));
        Effective e = configService.effective(workspaceId)
                .orElseThrow(() -> ApiException.notConfigured("No AI provider is configured"));
        try {
            LlmResult r = providers.get(e.provider()).complete(new LlmRequest("Reply with exactly: OK",
                    List.of(LlmMessage.user("Connection test")), 256), e.settings());
            return new TestResult(true, "Connected successfully", r.model());
        } catch (LlmException ex) {
            return new TestResult(false, ex.getMessage(), e.settings().model());
        }
    }

    private static String limit(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "\n…[truncated]";
    }
}
