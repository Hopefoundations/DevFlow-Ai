package com.devflow.ai.provider;

import java.time.Duration;
import java.util.List;

/**
 * Provider-neutral interface for large language models. The rest of the application only talks
 * to this interface; each vendor gets an adapter (Anthropic, OpenAI-compatible, ...).
 */
public interface LlmProvider {

    ProviderType type();

    LlmResult complete(LlmRequest request, ProviderSettings settings);

    enum ProviderType { ANTHROPIC, OPENAI_COMPATIBLE }

    record LlmMessage(String role, String content) {
        public static LlmMessage user(String content) {
            return new LlmMessage("user", content);
        }

        public static LlmMessage assistant(String content) {
            return new LlmMessage("assistant", content);
        }
    }

    record LlmRequest(String systemPrompt, List<LlmMessage> messages, int maxTokens) {
    }

    record ProviderSettings(String apiKey, String model, String baseUrl, Duration timeout) {
    }

    record LlmResult(String text, String model, String stopReason, long inputTokens, long outputTokens) {
    }

    /** Provider failure with a user-safe message (never includes the API key). */
    class LlmException extends RuntimeException {
        public enum Kind { AUTH, RATE_LIMIT, UNAVAILABLE, REFUSAL, BAD_REQUEST, OTHER }

        private final Kind kind;

        public LlmException(Kind kind, String message) {
            super(message);
            this.kind = kind;
        }

        public Kind kind() {
            return kind;
        }
    }
}
