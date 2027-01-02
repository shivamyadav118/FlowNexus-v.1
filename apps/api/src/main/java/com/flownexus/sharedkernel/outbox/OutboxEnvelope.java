package com.flownexus.sharedkernel.outbox;

import java.time.Instant;
import java.util.UUID;

/**
 * Generic, business-agnostic Outbox event envelope (CR-08 / OUTBOX-01).
 * Domain-specific event payloads belong to their owning modules (e.g., workflowruntime.api).
 */
public record OutboxEnvelope(
        UUID eventId,
        UUID tenantId,
        String correlationId,
        String aggregateType,
        UUID aggregateId,
        String eventType,
        String payloadJson,
        int attemptCount,
        Instant createdAt
) {
}
