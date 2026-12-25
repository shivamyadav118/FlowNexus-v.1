package com.flownexus.modules.organization.infrastructure;

import com.flownexus.modules.organization.domain.OrganizationSettings;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationSettingsRepository extends JpaRepository<OrganizationSettings, UUID> {
    Optional<OrganizationSettings> findByTenantId(UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM OrganizationSettings s WHERE s.tenantId = :tenantId")
    Optional<OrganizationSettings> findByTenantIdForUpdate(@Param("tenantId") UUID tenantId);
}
