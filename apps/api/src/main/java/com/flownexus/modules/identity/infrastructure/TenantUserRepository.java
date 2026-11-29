package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.TenantUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Tenant-scoped user repository: all lookups require tenantId to prevent cross-tenant IDOR.
 */
public interface TenantUserRepository extends JpaRepository<TenantUser, UUID> {

    Optional<TenantUser> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<TenantUser> findByTenantIdAndNormalizedEmail(UUID tenantId, String normalizedEmail);
}
