package com.flownexus.modules.reportingexport.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "report_definitions")
public class ReportDefinition {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "report_key", nullable = false, length = 96)
    private String reportKey;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, length = 48)
    private String category;

    @Column(name = "data_source", nullable = false, length = 64)
    private String dataSource;

    @Column(name = "columns_json", nullable = false, columnDefinition = "TEXT")
    private String columnsJson;

    @Column(name = "default_filters_json", columnDefinition = "TEXT")
    private String defaultFiltersJson;

    @Column(name = "sort_field", length = 64)
    private String sortField;

    @Column(name = "sort_direction", nullable = false, length = 8)
    private String sortDirection = "DESC";

    @Column(name = "group_by_field", length = 64)
    private String groupByField;

    @Column(name = "output_format", nullable = false, length = 16)
    private String outputFormat = "CSV";

    @Column(name = "visibility_scope", nullable = false, length = 32)
    private String visibilityScope = "ORG_ADMIN";

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ReportDefinition() {}

    public ReportDefinition(UUID tenantId, UUID organizationId, String reportKey, String name, String description,
                            String category, String dataSource, String columnsJson, String defaultFiltersJson,
                            String sortField, String sortDirection, String groupByField,
                            String outputFormat, String visibilityScope, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.reportKey = reportKey.trim().toUpperCase();
        this.name = name.trim();
        this.description = description;
        this.category = category.trim().toUpperCase();
        this.dataSource = dataSource.trim().toUpperCase();
        this.columnsJson = columnsJson;
        this.defaultFiltersJson = defaultFiltersJson;
        this.sortField = sortField;
        this.sortDirection = (sortDirection == null || sortDirection.isBlank()) ? "DESC" : sortDirection.trim().toUpperCase();
        this.groupByField = groupByField;
        this.outputFormat = (outputFormat == null || outputFormat.isBlank()) ? "CSV" : outputFormat.trim().toUpperCase();
        this.visibilityScope = (visibilityScope == null || visibilityScope.isBlank()) ? "ORG_ADMIN" : visibilityScope.trim().toUpperCase();
        this.status = "ACTIVE";
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void update(String name, String description, String columnsJson, String defaultFiltersJson,
                       String sortField, String sortDirection, String groupByField,
                       String outputFormat, String visibilityScope) {
        if (name != null && !name.isBlank()) this.name = name.trim();
        this.description = description;
        if (columnsJson != null && !columnsJson.isBlank()) this.columnsJson = columnsJson;
        this.defaultFiltersJson = defaultFiltersJson;
        this.sortField = sortField;
        if (sortDirection != null && !sortDirection.isBlank()) this.sortDirection = sortDirection.trim().toUpperCase();
        this.groupByField = groupByField;
        if (outputFormat != null && !outputFormat.isBlank()) this.outputFormat = outputFormat.trim().toUpperCase();
        if (visibilityScope != null && !visibilityScope.isBlank()) this.visibilityScope = visibilityScope.trim().toUpperCase();
        this.updatedAt = Instant.now();
    }

    public void archive() {
        this.status = "ARCHIVED";
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getReportKey() { return reportKey; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getCategory() { return category; }
    public String getDataSource() { return dataSource; }
    public String getColumnsJson() { return columnsJson; }
    public String getDefaultFiltersJson() { return defaultFiltersJson; }
    public String getSortField() { return sortField; }
    public String getSortDirection() { return sortDirection; }
    public String getGroupByField() { return groupByField; }
    public String getOutputFormat() { return outputFormat; }
    public String getVisibilityScope() { return visibilityScope; }
    public String getStatus() { return status; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
