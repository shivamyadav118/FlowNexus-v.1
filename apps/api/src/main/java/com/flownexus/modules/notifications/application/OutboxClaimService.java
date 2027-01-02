package com.flownexus.modules.notifications.application;

import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.sharedkernel.outbox.OutboxEnvelope;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Phase 1 (Tx A) of the 3-Phase Transactional Outbox:
 * Claims due PENDING/RETRY_SCHEDULED events using FOR UPDATE SKIP LOCKED,
 * acquires a time-bounded lease, increments attemptCount, and commits immediately.
 */
@Service
public class OutboxClaimService {

    private final OutboxEventRepository outboxRepo;

    public OutboxClaimService(OutboxEventRepository outboxRepo) {
        this.outboxRepo = outboxRepo;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<OutboxEnvelope> claimBatch(String workerId, Duration leaseDuration, int batchSize) {
        Instant now = Instant.now();
        List<OutboxEvent> claimed = outboxRepo.findDueForClaimSkipLocked(now, Math.max(1, batchSize));
        for (OutboxEvent event : claimed) {
            event.claim(workerId, leaseDuration, now);
        }
        if (!claimed.isEmpty()) {
            outboxRepo.saveAll(claimed);
        }
        return claimed.stream().map(OutboxEvent::toEnvelope).toList();
    }
}
