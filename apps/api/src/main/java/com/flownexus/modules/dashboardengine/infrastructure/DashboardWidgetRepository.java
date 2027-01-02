package com.flownexus.modules.dashboardengine.infrastructure;

import com.flownexus.modules.dashboardengine.domain.DashboardWidget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface DashboardWidgetRepository extends JpaRepository<DashboardWidget, UUID> {
    List<DashboardWidget> findByTenantIdAndDashboardIdOrderByPositionOrderAsc(UUID tenantId, UUID dashboardId);
}
