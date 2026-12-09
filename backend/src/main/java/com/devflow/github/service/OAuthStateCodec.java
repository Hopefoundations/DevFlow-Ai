package com.devflow.github.service;

import com.devflow.common.crypto.Tokens;
import com.devflow.config.DevFlowProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Signed, expiring OAuth "state" parameter: {@code base64(workspaceId|userId|expiry|nonce).hmac}.
 * Binds the GitHub callback to the user and workspace that started it and prevents CSRF / forgery.
 */
@Component
public class OAuthStateCodec {

    public record State(UUID workspaceId, UUID userId) {
    }

    private static final Duration TTL = Duration.ofMinutes(10);
    private final byte[] key;

    public OAuthStateCodec(DevFlowProperties properties) {
        // Derive a separate key from the JWT secret so the two uses never share a raw key.
        this.key = Tokens.hmacSha256(properties.security().jwtSecret().getBytes(StandardCharsets.UTF_8),
                "github-oauth-state".getBytes(StandardCharsets.UTF_8));
    }

    public String encode(UUID workspaceId, UUID userId) {
        String payload = workspaceId + "|" + userId + "|" + Instant.now().plus(TTL).getEpochSecond() + "|" + Tokens.randomUrlSafe(12);
        String p = b64(payload.getBytes(StandardCharsets.UTF_8));
        return p + "." + b64(Tokens.hmacSha256(key, p.getBytes(StandardCharsets.UTF_8)));
    }

    /** @return the decoded state, or null if it is malformed, tampered with or expired */
    public State decode(String state) {
        if (state == null || state.length() > 512) {
            return null;
        }
        int dot = state.indexOf('.');
        if (dot <= 0) {
            return null;
        }
        String p = state.substring(0, dot);
        String expected = b64(Tokens.hmacSha256(key, p.getBytes(StandardCharsets.UTF_8)));
        if (!Tokens.constantTimeEquals(expected, state.substring(dot + 1))) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(p), StandardCharsets.UTF_8).split("\\|");
            if (parts.length != 4 || Instant.now().getEpochSecond() > Long.parseLong(parts[2])) {
                return null;
            }
            return new State(UUID.fromString(parts[0]), UUID.fromString(parts[1]));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String b64(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
