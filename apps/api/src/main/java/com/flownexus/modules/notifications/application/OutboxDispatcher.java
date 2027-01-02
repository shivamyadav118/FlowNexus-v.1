package com.flownexus.modules.notifications.application;

import com.flownexus.sharedkernel.outbox.OutboxEnvelope;
import com.flownexus.sharedkernel.outbox.OutboxEventHandler;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 3-Phase Transactional Outbox Dispatcher (OUTBOX-01 / CR-16):
 * 1. Tx A (OutboxClaimService): claims batch with FOR UPDATE SKIP LOCKED + lease.
 * 2. External Dispatch (this class, ZERO DB transaction held): runs handlers on bounded pool.
 * 3. Tx B (OutboxAckService): marks DISPATCHED or schedules jittered retry / DEAD_LETTER.
 */
@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final UUID WORKER_ACTOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final OutboxClaimService claimService;
    private final OutboxAckService ackService;
    private final List<OutboxEventHandler> handlers;
    private final ExecutorService workerPool;
    private final String workerId;
    private final Duration leaseDuration;
    private final int batchSize;
    private final boolean workerEnabled;

    private final AtomicLong dispatchedCounter = new AtomicLong();
    private final AtomicLong failedCounter = new AtomicLong();

    public OutboxDispatcher(
            OutboxClaimService claimService,
            OutboxAckService ackService,
            List<OutboxEventHandler> handlers,
            @Value("${flownexus.outbox.worker-enabled:true}") boolean workerEnabled,
            @Value("${flownexus.outbox.batch-size:20}") int batchSize,
            @Value("${flownexus.outbox.lease-seconds:60}") long leaseSeconds,
            @Value("${flownexus.outbox.worker-threads:4}") int workerThreads
    ) {
        this.claimService = claimService;
        this.ackService = ackService;
        this.handlers = handlers == null ? List.of() : handlers;
        this.workerEnabled = workerEnabled;
        this.batchSize = Math.max(1, batchSize);
        this.leaseDuration = Duration.ofSeconds(Math.max(5L, leaseSeconds));
        this.workerId = "outbox-worker-" + UUID.randomUUID().toString().substring(0, 8);
        this.workerPool = Executors.newFixedThreadPool(Math.max(1, workerThreads));
    }

    @Scheduled(fixedDelayString = "${flownexus.outbox.poll-interval-ms:5000}")
    public void scheduledPoll() {
        if (!workerEnabled) {
            return;
        }
        dispatchBatch();
    }

    @Scheduled(fixedDelayString = "${flownexus.outbox.lease-sweep-interval-ms:30000}")
    public void scheduledLeaseSweep() {
        if (!workerEnabled) {
            return;
        }
        int reclaimed = ackService.reclaimExpiredLeases();
        if (reclaimed > 0) {
            log.warn("Reclaimed {} expired IN_FLIGHT outbox leases", reclaimed);
        }
    }

    /**
     * Executes one full 3-phase cycle (Tx A -> External Dispatch without DB Tx -> Tx B).
     * Also callable directly in deterministic integration tests.
     */
    public int dispatchBatch() {
        List<OutboxEnvelope> claimed = claimService.claimBatch(workerId, leaseDuration, batchSize);
        if (claimed.isEmpty()) {
            return 0;
        }
        List<CompletableFuture<Void>> futures = claimed.stream()
                .map(envelope -> CompletableFuture.runAsync(() -> dispatchSingle(envelope), workerPool))
                .toList();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        return claimed.size();
    }

    private void dispatchSingle(OutboxEnvelope envelope) {
        setWorkerContext(envelope);
        try {
            for (OutboxEventHandler handler : handlers) {
                if (handler.supports(envelope.eventType(), envelope.aggregateType())) {
                    handler.handle(envelope);
                }
            }
            ackService.markDispatched(envelope.eventId());
            dispatchedCounter.incrementAndGet();
        } catch (RuntimeException ex) {
            failedCounter.incrementAndGet();
            log.warn("Outbox dispatch failed for eventId={} tenantId={} attempt={}: {}",
                    envelope.eventId(), envelope.tenantId(), envelope.attemptCount(), ex.getMessage());
            ackService.recordFailure(envelope.eventId(), ex.getClass().getSimpleName() + ": " + ex.getMessage());
        } finally {
            clearWorkerContext();
        }
    }

    private void setWorkerContext(OutboxEnvelope envelope) {
        AuthenticatedPrincipal workerPrincipal = new AuthenticatedPrincipal(
                WORKER_ACTOR_ID,
                PrincipalScope.TENANT,
                envelope.tenantId(),
                envelope.tenantId(),
                "outbox-worker@flownexus.internal",
                java.util.Set.of("ROLE_SYSTEM_WORKER"),
                0L,
                envelope.eventId().toString()
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(workerPrincipal, null, List.of()));
        MDC.put("tenantId", envelope.tenantId().toString());
        MDC.put("eventId", envelope.eventId().toString());
        if (envelope.correlationId() != null) {
            MDC.put("correlationId", envelope.correlationId());
        }
    }

    private void clearWorkerContext() {
        SecurityContextHolder.clearContext();
        MDC.remove("tenantId");
        MDC.remove("eventId");
        MDC.remove("correlationId");
    }

    public long getDispatchedCount() {
        return dispatchedCounter.get();
    }

    public long getFailedCount() {
        return failedCounter.get();
    }

    @PreDestroy
    public void shutdown() {
        workerPool.shutdown();
        try {
            if (!workerPool.awaitTermination(10, TimeUnit.SECONDS)) {
                workerPool.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            workerPool.shutdownNow();
        }
    }
}
