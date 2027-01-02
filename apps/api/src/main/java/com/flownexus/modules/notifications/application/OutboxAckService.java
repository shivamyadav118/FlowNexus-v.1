package com.flownexus.modules.notifications.application;

import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Phase 3 (Tx B) of the 3-Phase Transactional Outbox:
 * Marks DISPATCHED on success, schedules jittered exponential backoff on transient failure,
 * transitions to DEAD_LETTER on exhaustion, and recovers expired IN_FLIGHT leases.
 */
@Service
public class OutboxAckService {

    private final OutboxEventRepository outboxRepo;
    private final long baseBackoffMs;
    private final long maxBackoffMs;

    public OutboxAckService(
            OutboxEventRepository outboxRepo,
            @Value("${flownexus.outbox.base-backoff-ms:5000}") long baseBackoffMs,
            @Value("${flownexus.outbox.max-backoff-ms:300000}") long maxBackoffMs
    ) {
        this.outboxRepo = outboxRepo;
        this.baseBackoffMs = Math.max(100L, baseBackoffMs);
        this.maxBackoffMs = Math.max(this.baseBackoffMs, maxBackoffMs);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markDispatched(UUID eventId) {
        outboxRepo.findById(eventId).ifPresent(event -> {
            event.markDispatched(Instant.now());
            outboxRepo.save(event);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(UUID eventId, String errorMessage) {
        Instant now = Instant.now();
        outboxRepo.findById(eventId).ifPresent(event -> {
            if (event.getAttemptCount() >= event.getMaxAttempts()) {
                event.markDeadLetter(errorMessage, now);
            } else {
                Duration backoff = computeJitteredBackoff(event.getAttemptCount());
                event.scheduleRetry(errorMessage, now.plus(backoff));
            }
            outboxRepo.save(event);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int reclaimExpiredLeases() {
        Instant now = Instant.now();
        List<OutboxEvent> expired = outboxRepo.findExpiredInFlight(now);
        for (OutboxEvent event : expired) {
            if (event.getAttemptCount() >= event.getMaxAttempts()) {
                event.markDeadLetter("Lease expired while IN_FLIGHT (worker crash/timeout)", now);
            } else {
                Duration backoff = computeJitteredBackoff(event.getAttemptCount());
                event.scheduleRetry("Lease expired while IN_FLIGHT; rescheduled", now.plus(backoff));
            }
        }
        if (!expired.isEmpty()) {
            outboxRepo.saveAll(expired);
        }
        return expired.size();
    }

    Duration computeJitteredBackoff(int attemptCount) {
        int exp = Math.max(0, Math.min(10, attemptCount - 1));
        long raw = baseBackoffMs * (1L << exp);
        long capped = Math.min(maxBackoffMs, raw);
        double jitter = ThreadLocalRandom.current().nextDouble(0.5, 1.0);
        return Duration.ofMillis(Math.max(50L, Math.round(capped * jitter)));
    }
}
