package com.flownexus.sharedkernel.security;

import java.util.Set;
import java.util.UUID;

/**
 * Immutable server-derived authenticated principal.
 * Tenant scope is populated exclusively for TENANT principals from verified identity/membership.
 */
public record AuthenticatedPrincipal(
        UUID actorId,
        PrincipalScope scope,
        UUID tenantId,
        UUID organizationId,
        String email,
        Set<String> roles,
        long tokenVersion,
        String tokenId
) {
    public boolean isPlatform() {
        return scope == PrincipalScope.PLATFORM;
    }

    public boolean isTenant() {
        return scope == PrincipalScope.TENANT && tenantId != null;
    }
}
