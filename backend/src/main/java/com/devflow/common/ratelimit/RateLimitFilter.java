package com.devflow.common.ratelimit;

import com.devflow.common.error.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Per-IP rate limits for unauthenticated, abuse-prone endpoints (credential stuffing,
 * token refresh floods, webhook floods). Authenticated per-user limits (HTTP execution, AI)
 * are applied inside the relevant services.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimiter limiter;
    private final ClientIpResolver ipResolver;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(RateLimiter limiter, ClientIpResolver ipResolver, ObjectMapper objectMapper) {
        this.limiter = limiter;
        this.ipResolver = ipResolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String ip = ipResolver.resolve(request);
        boolean allowed = true;

        if ("POST".equals(request.getMethod())) {
            if (path.equals("/api/auth/login") || path.equals("/api/auth/register")) {
                allowed = limiter.tryConsume("auth:" + ip, 10, Duration.ofMinutes(1));
            } else if (path.equals("/api/auth/refresh")) {
                allowed = limiter.tryConsume("refresh:" + ip, 30, Duration.ofMinutes(1));
            } else if (path.startsWith("/api/hooks/")) {
                allowed = limiter.tryConsume("hook:" + ip, 120, Duration.ofMinutes(1));
            }
        }

        if (!allowed) {
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), ErrorResponse.of(429, "RATE_LIMITED",
                    "Too many requests. Please wait a minute and try again.", path));
            return;
        }
        chain.doFilter(request, response);
    }
}
