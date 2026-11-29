package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.TenantUserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TenantUserRoleRepository extends JpaRepository<TenantUserRole, UUID> {
    List<TenantUserRole> findByTenantIdAndUserId(UUID tenantId, UUID userId);
    void deleteByTenantIdAndUserId(UUID tenantId, UUID userId);
}
