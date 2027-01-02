package com.flownexus.modules.dashboardengine.spi;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only SPI owned by dashboard-engine (CR-09 / CR-13 / ARCH-DEC-03).
 * Business modules implement adapters wired at the Spring composition root (app-bootstrap).
 */
public interface DashboardWidgetDataProvider {

    record WidgetQueryContext(
            UUID tenantId,
            UUID actorId,
            Set<String> actorRoles,
            Map<String, String> filters,
            int page,
            int size
    ) {}

    record WidgetDataResponse(
            String widgetType,
            Map<String, Object> data,
            long totalCount,
            int page,
            int size
    ) {}

    String supportedWidgetType();

    WidgetDataResponse queryWidgetData(WidgetQueryContext context);
}
