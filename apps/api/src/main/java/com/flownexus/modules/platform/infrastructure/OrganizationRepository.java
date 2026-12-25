package com.flownexus.modules.platform.infrastructure;

import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<Organization, UUID>, JpaSpecificationExecutor<Organization> {
    Optional<Organization> findByTenantId(UUID tenantId);
    Optional<Organization> findByOrgCode(String orgCode);
    long countByStatus(OrganizationStatus status);
}
