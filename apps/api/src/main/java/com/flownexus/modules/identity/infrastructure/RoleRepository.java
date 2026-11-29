package com.flownexus.modules.identity.infrastructure;

import com.flownexus.modules.identity.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoleRepository extends JpaRepository<Role, UUID> {
    Optional<Role> findByScopeAndTenantIdIsNullAndCode(String scope, String code);
    Optional<Role> findByTenantIdAndCode(UUID tenantId, String code);
    List<Role> findByScopeAndTenantIdIsNull(String scope);
    List<Role> findByTenantId(UUID tenantId);
}
