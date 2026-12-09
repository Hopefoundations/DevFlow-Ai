package com.devflow.webhook.service;

import com.devflow.common.crypto.Tokens;
import com.devflow.webhook.domain.WebhookEndpoint.SignatureScheme;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookSignatureVerifierTest {

    private static final String SECRET = "whsec_test_secret_value_123456";
    private static final byte[] BODY = "{\"event\":\"ping\"}".getBytes(StandardCharsets.UTF_8);
    private static final Duration TOLERANCE = Duration.ofMinutes(5);
    private final Instant now = Instant.parse("2026-12-01T12:00:00Z");

    private Map<String, String> devflowHeaders(long ts, String signature) {
        return Map.of("x-devflow-timestamp", Long.toString(ts), "x-devflow-signature", signature);
    }

    @Test
    void acceptsValidDevflowSignature() {
        long ts = now.getEpochSecond();
        String sig = "v1=" + WebhookSignatureVerifier.devflowSignature(SECRET, ts, BODY);

        var result = WebhookSignatureVerifier.verify(SignatureScheme.DEVFLOW_HMAC_SHA256, SECRET,
                devflowHeaders(ts, sig), BODY, now, TOLERANCE);

        assertThat(result.valid()).isTrue();
    }

    @Test
    void acceptsAnyOfSeveralSignaturesForSecretRotation() {
        long ts = now.getEpochSecond();
        String sig = "v1=deadbeef, v1=" + WebhookSignatureVerifier.devflowSignature(SECRET, ts, BODY);

        assertThat(WebhookSignatureVerifier.verify(SignatureScheme.DEVFLOW_HMAC_SHA256, SECRET,
                devflowHeaders(ts, sig), BODY, now, TOLERANCE).valid()).isTrue();
    }

    @Test
    void rejectsWrongSecretTamperedBodyAndReplays() {
        long ts = now.getEpochSecond();
        String sig = "v1=" + WebhookSignatureVerifier.devflowSignature(SECRET, ts, BODY);

        assertThat(WebhookSignatureVerifier.verify(SignatureScheme.DEVFLOW_HMAC_SHA256, "other-secret",
                devflowHeaders(ts, sig), BODY, now, TOLERANCE).valid()).isFalse();
        assertThat(WebhookSignatureVerifier.verify(SignatureScheme.DEVFLOW_HMAC_SHA256, SECRET,
                devflowHeaders(ts, sig), "{\"event\":\"evil\"}".getBytes(StandardCharsets.UTF_8), now, TOLERANCE).valid())
                .isFalse();

        long old = now.minus(Duration.ofMinutes(6)).getEpochSecond();
        String oldSig = "v1=" + WebhookSignatureVerifier.devflowSignature(SECRET, old, BODY);
        var replay = WebhookSignatureVerifier.verify(SignatureScheme.DEVFLOW_HMAC_SHA256, SECRET,
                devflowHeaders(old, oldSig), BODY, now, TOLERANCE);
        assertThat(replay.valid()).isFalse();
        assertThat(replay.reason()).contains("replay");
    }

    @Test
    void rejectsMissingOrMalformedHeaders() {
        assertThat(WebhookSignatureVerifier.verify(SignatureScheme.DEVFLOW_HMAC_SHA256, SECRET, Map.of(), BODY, now,
                TOLERANCE).valid()).isFalse();
        assertThat(WebhookSignatureVerifier.verify(SignatureScheme.DEVFLOW_HMAC_SHA256, SECRET,
                Map.of("x-devflow-timestamp", "yesterday", "x-devflow-signature", "v1=00"), BODY, now, TOLERANCE)
                .valid()).isFalse();
    }

    @Test
    void verifiesGithubScheme() {
        String sig = "sha256=" + Tokens.hmacSha256Hex(SECRET, BODY);

        assertThat(WebhookSignatureVerifier.verify(SignatureScheme.GITHUB_HMAC_SHA256, SECRET,
                Map.of("x-hub-signature-256", sig), BODY, now, TOLERANCE).valid()).isTrue();
        assertThat(WebhookSignatureVerifier.verify(SignatureScheme.GITHUB_HMAC_SHA256, SECRET,
                Map.of("x-hub-signature-256", "sha256=00"), BODY, now, TOLERANCE).valid()).isFalse();
    }
}
