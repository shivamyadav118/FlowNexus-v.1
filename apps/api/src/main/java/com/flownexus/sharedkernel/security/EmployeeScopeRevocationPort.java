package com.flownexus.sharedkernel.security;

import java.util.UUID;

/**
 * Cross-module contract to revoke non-ORGANIZATION role scopes on employee transfer (OS-DEC-06).
 */
public interface EmployeeScopeRevocationPort {

    int revokeNonOrgScopesForUser(UUID tenantId, UUID userId);
}
