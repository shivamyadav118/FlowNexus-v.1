package com.flownexus.sharedkernel.security;

import java.util.Optional;
import java.util.UUID;

/**
 * Read-only port to reconstruct a live, active tenant user principal from authoritative DB state.
 */
public interface TenantPrincipalLookupPort {

    Optional<AuthenticatedPrincipal> loadActiveTenantPrincipal(UUID tenantId, UUID userId);
}
