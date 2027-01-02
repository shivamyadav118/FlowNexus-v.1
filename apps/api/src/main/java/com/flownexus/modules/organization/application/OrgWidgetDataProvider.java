package com.flownexus.modules.organization.application;

import com.flownexus.modules.dashboardengine.spi.DashboardWidgetDataProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Component
public class OrgWidgetDataProvider implements DashboardWidgetDataProvider {

    private final OrganizationStructureService orgService;
    private final StructureCatalogService catalogService;

    public OrgWidgetDataProvider(OrganizationStructureService orgService, StructureCatalogService catalogService) {
        this.orgService = orgService;
        this.catalogService = catalogService;
    }

    @Override
    public String supportedWidgetType() {
        return "ORG_STRUCTURE_KPI";
    }

    @Override
    @Transactional(readOnly = true)
    public WidgetDataResponse queryWidgetData(WidgetQueryContext context) {
        int activeDepts = orgService.listActiveDepartments(context.tenantId()).size();
        int activeBus = catalogService.listBusinessUnits(context.tenantId(), false).size();
        int activeBranches = catalogService.listBranches(context.tenantId(), false).size();
        int activeLocations = catalogService.listLocations(context.tenantId(), false, null).size();

        return new WidgetDataResponse(
                supportedWidgetType(),
                Map.of(
                        "activeDepartments", activeDepts,
                        "activeBusinessUnits", activeBus,
                        "activeBranches", activeBranches,
                        "activeLocations", activeLocations
                ),
                activeDepts,
                context.page(),
                context.size()
        );
    }
}
