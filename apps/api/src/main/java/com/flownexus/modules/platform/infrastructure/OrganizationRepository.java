package com.flownexus.modules.platform.infrastructure;

import com.flownexus.modules.platform.domain.Organization;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<Organization, UUID> {
    Optional<Organization> findByTenantId(UUID tenantId);
    Optional<Organization> findByOrgCode(String orgCode);
}
