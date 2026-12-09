package com.devflow.common.ratelimit;

import com.devflow.config.DevFlowProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * Determines the caller's IP. Forwarded headers are only trusted when explicitly enabled
 * (i.e. when the backend sits behind our own reverse proxy), otherwise anyone could spoof them
 * to bypass rate limits.
 */
@Component
public class ClientIpResolver {

    private final boolean trustForwarded;

    public ClientIpResolver(DevFlowProperties properties) {
        this.trustForwarded = properties.security().trustForwardedHeaders();
    }

    public String resolve(HttpServletRequest request) {
        if (trustForwarded) {
            String realIp = request.getHeader("X-Real-IP");
            if (realIp != null && !realIp.isBlank() && realIp.length() <= 64) {
                return realIp.trim();
            }
        }
        return request.getRemoteAddr();
    }
}
