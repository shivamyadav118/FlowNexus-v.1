package com.flownexus.modules.dashboardengine.infrastructure;

import com.flownexus.modules.dashboardengine.domain.DashboardDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface DashboardDefinitionRepository extends JpaRepository<DashboardDefinition, UUID> {
    List<DashboardDefinition> findByTenantIdAndStatusOrderByCreatedAtDesc(UUID tenantId, String status);
    Optional<DashboardDefinition> findByIdAndTenantId(UUID id, UUID tenantId);
}
