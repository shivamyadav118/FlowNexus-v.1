package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.ScopeStatus;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TenantUserRoleScopeRepository extends JpaRepository<TenantUserRoleScope, UUID> {

    List<TenantUserRoleScope> findByTenantIdAndTenantUserRoleIdAndScopeStatus(
            UUID tenantId, UUID tenantUserRoleId, ScopeStatus scopeStatus
    );

    List<TenantUserRoleScope> findByTenantIdAndTenantUserRoleIdInAndScopeStatus(
            UUID tenantId, Collection<UUID> tenantUserRoleIds, ScopeStatus scopeStatus
    );

    List<TenantUserRoleScope> findByTenantIdAndTenantUserRoleIdIn(
            UUID tenantId, Collection<UUID> tenantUserRoleIds
    );
}
