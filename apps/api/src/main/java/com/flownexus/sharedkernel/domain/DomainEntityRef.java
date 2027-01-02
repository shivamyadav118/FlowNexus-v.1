package com.flownexus.sharedkernel.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Generic, domain-agnostic reference to an entity owned by any bounded-context module (CR-08).
 */
public record DomainEntityRef(
        UUID tenantId,
        String moduleType,
        String entityType,
        UUID entityId
) {
    public DomainEntityRef {
        Objects.requireNonNull(tenantId, "tenantId is required");
        Objects.requireNonNull(moduleType, "moduleType is required");
        Objects.requireNonNull(entityType, "entityType is required");
        Objects.requireNonNull(entityId, "entityId is required");
    }
}
