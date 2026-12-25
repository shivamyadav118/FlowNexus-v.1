package com.flownexus.modules.identity.application;

import com.flownexus.sharedkernel.exception.RateLimitExceededException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window rate limiter enforcing both per-IP and per-identifier quotas.
 * Note: single-instance only; replace with Redis/Bucket4j for multi-instance deployments.
 */
@Component
public class LoginRateLimiter {

    private final int maxAttemptsPerMinute;
    private final int maxAttemptsPerIpPerMinute;
    private final ConcurrentHashMap<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(
            @Value("${flownexus.security.login-rate-limit-per-minute:20}") int maxAttemptsPerMinute,
            @Value("${flownexus.security.ip-rate-limit-per-minute:40}") int maxAttemptsPerIpPerMinute
    ) {
        this.maxAttemptsPerMinute = Math.max(1, maxAttemptsPerMinute);
        this.maxAttemptsPerIpPerMinute = Math.max(1, maxAttemptsPerIpPerMinute);
    }

    public void checkAndRecord(String key) {
        enforce("KEY:" + key, maxAttemptsPerMinute);
    }

    public void checkAndRecord(String key, int maxPerMinute) {
        enforce("KEY:" + key, Math.max(1, maxPerMinute));
    }

    public void checkIpAndIdentifier(String clientIp, String endpoint, String identifierKey) {
        if (clientIp != null && !clientIp.isBlank()) {
            enforce("IP:" + endpoint + ":" + clientIp.trim(), maxAttemptsPerIpPerMinute);
        }
        if (identifierKey != null && !identifierKey.isBlank()) {
            enforce("ID:" + endpoint + ":" + identifierKey, maxAttemptsPerMinute);
        }
    }

    private void enforce(String bucketKey, int limit) {
        Instant now = Instant.now();
        Instant cutoff = now.minus(1, ChronoUnit.MINUTES);
        Deque<Instant> bucket = attempts.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (bucket) {
            while (!bucket.isEmpty() && bucket.peekFirst().isBefore(cutoff)) {
                bucket.pollFirst();
            }
            if (bucket.size() >= limit) {
                throw new RateLimitExceededException("Too many authentication attempts. Please try again shortly.");
            }
            bucket.addLast(now);
        }
    }
}
