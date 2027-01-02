package com.flownexus.modules.dashboardengine.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dashboard_widgets")
public class DashboardWidget {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "dashboard_id", nullable = false, updatable = false)
    private UUID dashboardId;

    @Column(name = "widget_type", nullable = false, length = 64)
    private String widgetType;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "position_order", nullable = false)
    private int positionOrder = 1;

    @Column(name = "required_permission", length = 128)
    private String requiredPermission;

    @Column(name = "config_json", columnDefinition = "TEXT")
    private String configJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected DashboardWidget() {}

    public DashboardWidget(
            UUID tenantId, UUID dashboardId, String widgetType,
            String title, int positionOrder, String requiredPermission, String configJson
    ) {
        this.tenantId = tenantId;
        this.dashboardId = dashboardId;
        this.widgetType = widgetType;
        this.title = title;
        this.positionOrder = positionOrder;
        this.requiredPermission = requiredPermission;
        this.configJson = configJson;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getDashboardId() { return dashboardId; }
    public String getWidgetType() { return widgetType; }
    public String getTitle() { return title; }
    public int getPositionOrder() { return positionOrder; }
    public String getRequiredPermission() { return requiredPermission; }
    public String getConfigJson() { return configJson; }
    public Instant getCreatedAt() { return createdAt; }
}
