package com.devflow.common.ratelimit;

import com.devflow.common.error.ApiException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory token-bucket rate limiter.
 *
 * <p>Each key (e.g. "login:203.0.113.5") gets a bucket of {@code capacity} tokens that refills
 * fully over {@code period}. This is per-instance; when running several backend replicas,
 * swap this for a shared store (Redis/Bucket4j). Documented in docs/SECURITY.md.
 */
@Component
public class RateLimiter {

    private static final long IDLE_EVICTION_NANOS = Duration.ofHours(1).toNanos();

    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public boolean tryConsume(String key, int capacity, Duration period) {
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(capacity, period));
        return bucket.tryConsume();
    }

    /** Throws HTTP 429 if the bucket is empty. */
    public void check(String key, int capacity, Duration period) {
        if (!tryConsume(key, capacity, period)) {
            throw ApiException.tooManyRequests();
        }
    }

    @Scheduled(fixedDelay = 600_000)
    void evictIdle() {
        long now = System.nanoTime();
        buckets.entrySet().removeIf(e -> now - e.getValue().lastAccess > IDLE_EVICTION_NANOS);
    }

    int size() {
        return buckets.size();
    }

    private static final class Bucket {
        private final int capacity;
        private final double refillPerNano;
        private double tokens;
        private long lastRefill;
        private volatile long lastAccess;

        Bucket(int capacity, Duration period) {
            this.capacity = capacity;
            this.refillPerNano = (double) capacity / period.toNanos();
            this.tokens = capacity;
            this.lastRefill = System.nanoTime();
            this.lastAccess = lastRefill;
        }

        synchronized boolean tryConsume() {
            long now = System.nanoTime();
            tokens = Math.min(capacity, tokens + (now - lastRefill) * refillPerNano);
            lastRefill = now;
            lastAccess = now;
            if (tokens >= 1) {
                tokens -= 1;
                return true;
            }
            return false;
        }
    }
}
