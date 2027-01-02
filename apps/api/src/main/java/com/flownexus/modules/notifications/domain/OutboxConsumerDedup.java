package com.flownexus.modules.notifications.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "outbox_consumer_dedup",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_outbox_consumer_dedup",
                columnNames = {"tenant_id", "event_id", "consumer_name"}
        )
)
public class OutboxConsumerDedup {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "consumer_name", nullable = false, length = 128)
    private String consumerName;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt = Instant.now();

    protected OutboxConsumerDedup() {}

    public OutboxConsumerDedup(UUID tenantId, UUID eventId, String consumerName) {
        this.tenantId = tenantId;
        this.eventId = eventId;
        this.consumerName = consumerName;
        this.processedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getEventId() { return eventId; }
    public String getConsumerName() { return consumerName; }
    public Instant getProcessedAt() { return processedAt; }
}
