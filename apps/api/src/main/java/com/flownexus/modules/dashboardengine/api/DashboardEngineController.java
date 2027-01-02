package com.flownexus.modules.dashboardengine.api;

import com.flownexus.modules.dashboardengine.application.DashboardEngineService;
import com.flownexus.modules.dashboardengine.domain.DashboardDefinition;
import com.flownexus.modules.dashboardengine.domain.DashboardWidget;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/dashboards")
public class DashboardEngineController {

    private final DashboardEngineService service;

    public DashboardEngineController(DashboardEngineService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<DashboardResponse> listDashboards() {
        return service.listDashboards(TenantContext.requireTenantId()).stream().map(DashboardResponse::from).toList();
    }

    @GetMapping("/widget-types")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<String> listWidgetTypes() {
        return service.listRegisteredWidgetTypes();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DashboardResponse createDashboard(@Valid @RequestBody CreateDashboardRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DashboardResponse.from(service.createDashboard(
                principal.tenantId(), principal.organizationId(), req.name(), req.description(), principal));
    }

    @PostMapping("/{id}/widgets")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public WidgetResponse addWidget(@PathVariable UUID id, @Valid @RequestBody AddWidgetRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return WidgetResponse.from(service.addWidget(
                principal.tenantId(), id, req.widgetType(), req.title(),
                req.positionOrder(), req.requiredPermission(), req.configJson(), principal));
    }

    @GetMapping("/{id}/data")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<Map<String, Object>> queryDashboardData(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) Map<String, String> filters
    ) {
        var principal = TenantContext.requireTenantPrincipal();
        return service.queryDashboardWidgets(principal.tenantId(), id, principal, filters, page, size);
    }

    public record CreateDashboardRequest(@NotBlank String name, String description) {}
    public record AddWidgetRequest(@NotBlank String widgetType, @NotBlank String title, int positionOrder, String requiredPermission, String configJson) {}

    public record DashboardResponse(UUID id, UUID tenantId, String name, String description, String status, Instant createdAt) {
        static DashboardResponse from(DashboardDefinition d) {
            return new DashboardResponse(d.getId(), d.getTenantId(), d.getName(), d.getDescription(), d.getStatus(), d.getCreatedAt());
        }
    }

    public record WidgetResponse(UUID id, UUID dashboardId, String widgetType, String title, int positionOrder, String requiredPermission) {
        static WidgetResponse from(DashboardWidget w) {
            return new WidgetResponse(w.getId(), w.getDashboardId(), w.getWidgetType(), w.getTitle(), w.getPositionOrder(), w.getRequiredPermission());
        }
    }
}
