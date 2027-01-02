package com.flownexus.modules.dashboardengine.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.dashboardengine.domain.DashboardDefinition;
import com.flownexus.modules.dashboardengine.domain.DashboardWidget;
import com.flownexus.modules.dashboardengine.infrastructure.DashboardDefinitionRepository;
import com.flownexus.modules.dashboardengine.infrastructure.DashboardWidgetRepository;
import com.flownexus.modules.dashboardengine.spi.DashboardWidgetDataProvider;
import com.flownexus.sharedkernel.ai.DashboardConfigPublicationPort;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DashboardEngineService implements DashboardConfigPublicationPort {

    private final DashboardDefinitionRepository defRepo;
    private final DashboardWidgetRepository widgetRepo;
    private final Map<String, DashboardWidgetDataProvider> providersByType;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final AuditService auditService;

    public DashboardEngineService(
            DashboardDefinitionRepository defRepo,
            DashboardWidgetRepository widgetRepo,
            List<DashboardWidgetDataProvider> providers,
            AuthorizationEvaluator authorizationEvaluator,
            AuditService auditService
    ) {
        this.defRepo = defRepo;
        this.widgetRepo = widgetRepo;
        this.authorizationEvaluator = authorizationEvaluator;
        this.auditService = auditService;
        this.providersByType = new LinkedHashMap<>();
        if (providers != null) {
            for (DashboardWidgetDataProvider p : providers) {
                this.providersByType.put(p.supportedWidgetType(), p);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<DashboardDefinition> listDashboards(UUID tenantId) {
        return defRepo.findByTenantIdAndStatusOrderByCreatedAtDesc(tenantId, "ACTIVE");
    }

    @Transactional(readOnly = true)
    public DashboardDefinition getDashboard(UUID tenantId, UUID dashboardId) {
        return defRepo.findByIdAndTenantId(dashboardId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Dashboard not found"));
    }

    @Transactional
    public DashboardDefinition createDashboard(
            UUID tenantId, UUID organizationId, String name, String description, AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        DashboardDefinition saved = defRepo.save(new DashboardDefinition(
                tenantId, organizationId, name.trim(), description, actor.actorId()));
        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "DashboardDefinition", saved.getId().toString(), "DASHBOARD_CREATED", "DASHBOARD_ENGINE_API", saved.getName());
        return saved;
    }

    @Transactional
    public DashboardWidget addWidget(
            UUID tenantId, UUID dashboardId, String widgetType, String title,
            int positionOrder, String requiredPermission, String configJson, AuthenticatedPrincipal actor
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        DashboardDefinition def = getDashboard(tenantId, dashboardId);
        DashboardWidget saved = widgetRepo.save(new DashboardWidget(
                tenantId, def.getId(), widgetType.trim().toUpperCase(), title.trim(),
                positionOrder, requiredPermission, configJson));
        auditService.recordTenantEvent(tenantId, def.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "DashboardWidget", saved.getId().toString(), "DASHBOARD_WIDGET_ADDED", "DASHBOARD_ENGINE_API", saved.getWidgetType());
        return saved;
    }

    /**
     * Read-only dashboard query via SPI adapters (CR-09, HTTP Read Rule).
     * Filters widgets dynamically by requiredPermission without hardcoded roles/departments.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> queryDashboardWidgets(
            UUID tenantId, UUID dashboardId, AuthenticatedPrincipal actor,
            Map<String, String> filters, int page, int size
    ) {
        getDashboard(tenantId, dashboardId);
        List<DashboardWidget> widgets = widgetRepo.findByTenantIdAndDashboardIdOrderByPositionOrderAsc(tenantId, dashboardId);
        var ctx = new DashboardWidgetDataProvider.WidgetQueryContext(
                tenantId, actor.actorId(), actor.roles(), filters == null ? Map.of() : filters, page, size);

        return widgets.stream()
                .filter(w -> w.getRequiredPermission() == null || w.getRequiredPermission().isBlank()
                        || authorizationEvaluator.hasAccess(actor, w.getRequiredPermission(), ResourceTargetDescriptor.forOrganization(tenantId)))
                .map(w -> {
                    DashboardWidgetDataProvider provider = providersByType.get(w.getWidgetType());
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", w.getId());
                    item.put("widgetType", w.getWidgetType());
                    item.put("title", w.getTitle());
                    item.put("positionOrder", w.getPositionOrder());
                    if (provider != null) {
                        var resp = provider.queryWidgetData(ctx);
                        item.put("data", resp.data());
                        item.put("totalCount", resp.totalCount());
                    } else {
                        item.put("data", Map.of("status", "NO_PROVIDER_REGISTERED"));
                        item.put("totalCount", 0L);
                    }
                    return item;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<String> listRegisteredWidgetTypes() {
        return List.copyOf(providersByType.keySet());
    }

    @Override
    @Transactional
    public void publish(UUID tenantId, UUID organizationId, UUID actorId, DashboardConfigProposalPayload payload) {
        DashboardDefinition def = defRepo.save(new DashboardDefinition(
                tenantId, organizationId, payload.dashboardName(), "Published from AI Configurator", actorId));
        if (payload.widgets() != null) {
            for (WidgetSpec w : payload.widgets()) {
                widgetRepo.save(new DashboardWidget(
                        tenantId, def.getId(), w.widgetType().trim().toUpperCase(),
                        w.title(), w.positionOrder(), null, null));
            }
        }
        auditService.recordTenantEvent(tenantId, organizationId, actorId, "ROLE_TENANT_ORG_ADMIN",
                "DashboardDefinition", def.getId().toString(), "DASHBOARD_PUBLISHED_FROM_AI", "AI_CONFIG_PORT", def.getName());
    }

    private static String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().stream().findFirst().orElse("ROLE_TENANT_ORG_ADMIN");
    }
}
