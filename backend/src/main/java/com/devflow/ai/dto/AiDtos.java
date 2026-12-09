package com.devflow.ai.dto;

import com.devflow.ai.provider.LlmProvider.ProviderType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class AiDtos {

    private AiDtos() {
    }

    public enum Mode {
        GENERAL, HTTP_ERROR, API_ANALYSIS, STACK_TRACE, LOG_SUMMARY, DOCS_EXPLAIN, GENERATE_REQUEST
    }

    public enum Source { AI, FALLBACK }

    public enum ConfigSource { WORKSPACE, ENVIRONMENT, NONE }

    public record StatusDto(boolean configured, ConfigSource source, ProviderType provider, String model,
                            boolean canConfigure) {
    }

    public record ConfigDto(ProviderType provider, String model, String baseUrl, boolean enabled, boolean hasApiKey,
                            Instant updatedAt) {
    }

    public record ConfigRequest(
            @NotNull ProviderType provider,
            @Size(max = 120) String model,
            @Size(max = 500) String baseUrl,
            @Size(max = 500) String apiKey,
            Boolean enabled) {
    }

    public record HistoryMessage(@NotBlank @Pattern(regexp = "user|assistant") String role,
                                 @NotBlank @Size(max = 20_000) String content) {
    }

    public record ChatRequest(
            Mode mode,
            @NotBlank @Size(max = 20_000) String message,
            @Size(max = 60_000) String context,
            @Valid @Size(max = 20) List<HistoryMessage> history) {
    }

    public record ChatResponse(Source source, String provider, String model, String content, String notice,
                               boolean redacted, Long inputTokens, Long outputTokens) {
    }

    public record TestResult(boolean ok, String message, String model) {
    }
}
