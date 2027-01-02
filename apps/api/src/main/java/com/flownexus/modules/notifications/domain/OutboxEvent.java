package com.flownexus.modules.notifications.domain;

import com.flownexus.sharedkernel.outbox.OutboxEnvelope;
import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "aggregate_type", nullable = false)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OutboxStatus status = OutboxStatus.PENDING;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount = 0;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 5;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt = Instant.now();

    @Column(name = "locked_by", length = 128)
    private String lockedBy;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "dead_lettered_at")
    private Instant deadLetteredAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEvent() {}

    public OutboxEvent(UUID tenantId, String aggregateType, UUID aggregateId,
                       String eventType, String payloadJson) {
        this(tenantId, aggregateType, aggregateId, eventType, payloadJson, null, 5);
    }

    public OutboxEvent(UUID tenantId, String aggregateType, UUID aggregateId,
                       String eventType, String payloadJson, String correlationId, int maxAttempts) {
        this.tenantId = tenantId;
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payloadJson = payloadJson;
        this.correlationId = correlationId;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.status = OutboxStatus.PENDING;
        this.nextAttemptAt = Instant.now();
    }

    public void claim(String workerId, Duration leaseDuration, Instant now) {
        this.status = OutboxStatus.IN_FLIGHT;
        this.lockedBy = workerId;
        this.leaseExpiresAt = now.plus(leaseDuration);
        this.attemptCount += 1;
    }

    public void markDispatched(Instant now) {
        this.status = OutboxStatus.DISPATCHED;
        this.publishedAt = now;
        this.lockedBy = null;
        this.leaseExpiresAt = null;
        this.lastError = null;
    }

    public void scheduleRetry(String error, Instant nextAttemptAt) {
        this.status = OutboxStatus.RETRY_SCHEDULED;
        this.lockedBy = null;
        this.leaseExpiresAt = null;
        this.lastError = truncateError(error);
        this.nextAttemptAt = nextAttemptAt;
    }

    public void markDeadLetter(String error, Instant now) {
        this.status = OutboxStatus.DEAD_LETTER;
        this.lockedBy = null;
        this.leaseExpiresAt = null;
        this.lastError = truncateError(error);
        this.deadLetteredAt = now;
    }

    public void resetForReplay(Instant now) {
        if (this.status != OutboxStatus.DEAD_LETTER) {
            throw new IllegalStateException("Only DEAD_LETTER outbox events can be replayed.");
        }
        this.status = OutboxStatus.PENDING;
        this.attemptCount = 0;
        this.nextAttemptAt = now;
        this.lockedBy = null;
        this.leaseExpiresAt = null;
        this.lastError = null;
        this.deadLetteredAt = null;
    }

    public OutboxEnvelope toEnvelope() {
        return new OutboxEnvelope(
                id,
                tenantId,
                correlationId,
                aggregateType,
                aggregateId,
                eventType,
                payloadJson,
                attemptCount,
                createdAt
        );
    }

    private static String truncateError(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 1000 ? error : error.substring(0, 1000);
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getAggregateType() { return aggregateType; }
    public UUID getAggregateId() { return aggregateId; }
    public String getEventType() { return eventType; }
    public String getPayloadJson() { return payloadJson; }
    public OutboxStatus getStatus() { return status; }
    public String getCorrelationId() { return correlationId; }
    public int getAttemptCount() { return attemptCount; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public String getLockedBy() { return lockedBy; }
    public Instant getLeaseExpiresAt() { return leaseExpiresAt; }
    public String getLastError() { return lastError; }
    public Instant getDeadLetteredAt() { return deadLetteredAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPublishedAt() { return publishedAt; }
}
