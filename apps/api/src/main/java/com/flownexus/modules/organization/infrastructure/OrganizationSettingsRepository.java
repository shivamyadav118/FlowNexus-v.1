package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.OrganizationSettings;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationSettingsRepository extends JpaRepository<OrganizationSettings, UUID> {
    Optional<OrganizationSettings> findByTenantId(UUID tenantId);
}
