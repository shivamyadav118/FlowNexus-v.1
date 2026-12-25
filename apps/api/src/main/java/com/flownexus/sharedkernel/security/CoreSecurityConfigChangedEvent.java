package com.flownexus.sharedkernel.security;

import java.util.UUID;

public record CoreSecurityConfigChangedEvent(
        UUID eventId,
        UUID tenantId,
        UUID organizationId,
        UUID actorId,
        String actorRole,
        String changeType
) {
    public CoreSecurityConfigChangedEvent(
            UUID tenantId,
            UUID organizationId,
            UUID actorId,
            String actorRole,
            String changeType
    ) {
        this(UUID.randomUUID(), tenantId, organizationId, actorId, actorRole, changeType);
    }
}
