package com.devflow.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;

/**
 * All DevFlow-specific settings, bound from the {@code devflow.*} section of application.yml
 * (which itself reads environment variables). Validated at startup so a misconfigured
 * deployment fails fast with a clear message instead of misbehaving later.
 */
@Validated
@ConfigurationProperties(prefix = "devflow")
public record DevFlowProperties(
        @NotBlank String frontendUrl,
        @NotBlank String publicBaseUrl,
        @Valid @NotNull Security security,
        @Valid @NotNull HttpClient httpClient,
        @Valid @NotNull Webhooks webhooks,
        @Valid @NotNull Github github,
        @Valid @NotNull Ai ai) {

    public record Security(
            @NotBlank(message = "DEVFLOW_JWT_SECRET is required (min 32 characters)") String jwtSecret,
            @NotBlank String jwtIssuer,
            @NotNull Duration accessTokenTtl,
            @NotNull Duration refreshTokenTtl,
            @NotBlank(message = "DEVFLOW_ENCRYPTION_KEY is required (base64 of 32 bytes)") String encryptionKey,
            boolean cookieSecure,
            String corsAllowedOrigins,
            boolean trustForwardedHeaders,
            String bootstrapAdminEmail) {

        public List<String> corsOriginList() {
            if (corsAllowedOrigins == null || corsAllowedOrigins.isBlank()) {
                return List.of();
            }
            return Arrays.stream(corsAllowedOrigins.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
    }

    public record HttpClient(
            boolean allowPrivateNetworks,
            @NotNull Duration connectTimeout,
            @NotNull Duration defaultTimeout,
            @NotNull Duration maxTimeout,
            @Min(1024) int maxResponseBytes,
            @Min(1024) int maxRequestBodyBytes) {
    }

    public record Webhooks(
            @Min(1024) int maxPayloadBytes,
            @NotNull Duration signatureTolerance,
            @Min(1) int maxAttempts,
            boolean autoRetryEnabled) {
    }

    public record Github(
            String clientId,
            String clientSecret,
            String redirectUri,
            @NotBlank String apiBaseUrl,
            @NotBlank String oauthBaseUrl,
            boolean demoModeEnabled) {

        public boolean oauthConfigured() {
            return clientId != null && !clientId.isBlank()
                    && clientSecret != null && !clientSecret.isBlank()
                    && redirectUri != null && !redirectUri.isBlank();
        }
    }

    public record Ai(
            String provider,
            String apiKey,
            String model,
            String baseUrl,
            @Min(256) int maxTokens,
            @NotNull Duration timeout) {

        public boolean environmentConfigured() {
            return provider != null && !provider.isBlank() && apiKey != null && !apiKey.isBlank();
        }
    }
}
