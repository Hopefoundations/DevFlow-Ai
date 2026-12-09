package com.devflow.webhook.service;

import com.devflow.common.crypto.Tokens;
import com.devflow.webhook.domain.WebhookEndpoint.SignatureScheme;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Verifies HMAC-SHA256 webhook signatures with constant-time comparison.
 *
 * <p>DEVFLOW scheme signs {@code timestamp + "." + rawBody}; the timestamp must be within the
 * tolerance window, which blocks replay of captured requests. Several signatures may be sent
 * comma-separated (useful while rotating secrets). GITHUB scheme matches GitHub's
 * {@code X-Hub-Signature-256} header so a real GitHub repository webhook can be pointed at DevFlow.
 */
public final class WebhookSignatureVerifier {

    public static final String HEADER_TIMESTAMP = "x-devflow-timestamp";
    public static final String HEADER_SIGNATURE = "x-devflow-signature";
    public static final String HEADER_GITHUB_SIGNATURE = "x-hub-signature-256";

    public record Result(boolean valid, String reason) {
        static Result ok() {
            return new Result(true, null);
        }

        static Result fail(String reason) {
            return new Result(false, reason);
        }
    }

    private WebhookSignatureVerifier() {
    }

    /** @param headers header map with lower-case names */
    public static Result verify(SignatureScheme scheme, String secret, Map<String, String> headers, byte[] body,
                                Instant now, Duration tolerance) {
        return switch (scheme) {
            case DEVFLOW_HMAC_SHA256 -> verifyDevflow(secret, headers, body, now, tolerance);
            case GITHUB_HMAC_SHA256 -> verifyGithub(secret, headers, body);
        };
    }

    private static Result verifyDevflow(String secret, Map<String, String> headers, byte[] body, Instant now,
                                        Duration tolerance) {
        String ts = headers.get(HEADER_TIMESTAMP);
        String sig = headers.get(HEADER_SIGNATURE);
        if (ts == null || sig == null) {
            return Result.fail("Missing X-DevFlow-Timestamp or X-DevFlow-Signature header");
        }
        long epoch;
        try {
            epoch = Long.parseLong(ts.trim());
        } catch (NumberFormatException e) {
            return Result.fail("X-DevFlow-Timestamp must be Unix time in seconds");
        }
        if (Math.abs(now.getEpochSecond() - epoch) > tolerance.toSeconds()) {
            return Result.fail("Timestamp is outside the allowed window (possible replay)");
        }
        String expected = "v1=" + devflowSignature(secret, epoch, body);
        for (String candidate : sig.split(",")) {
            if (Tokens.constantTimeEquals(expected, candidate.trim())) {
                return Result.ok();
            }
        }
        return Result.fail("Signature does not match");
    }

    private static Result verifyGithub(String secret, Map<String, String> headers, byte[] body) {
        String sig = headers.get(HEADER_GITHUB_SIGNATURE);
        if (sig == null) {
            return Result.fail("Missing X-Hub-Signature-256 header");
        }
        String expected = "sha256=" + Tokens.hmacSha256Hex(secret, body);
        return Tokens.constantTimeEquals(expected, sig.trim()) ? Result.ok() : Result.fail("Signature does not match");
    }

    /** Hex HMAC of {@code timestamp + "." + body}; also used to sign test events. */
    public static String devflowSignature(String secret, long epochSeconds, byte[] body) {
        byte[] prefix = (epochSeconds + ".").getBytes(StandardCharsets.UTF_8);
        byte[] signed = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, signed, 0, prefix.length);
        System.arraycopy(body, 0, signed, prefix.length, body.length);
        return Tokens.hmacSha256Hex(secret, signed);
    }
}
