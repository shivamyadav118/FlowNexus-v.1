package com.flownexus.modules.reportingexport.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "report_execution_logs")
public class ReportExecutionLog {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "report_key", nullable = false, length = 96)
    private String reportKey;

    @Column(nullable = false, length = 48)
    private String category;

    @Column(name = "executed_by", nullable = false)
    private UUID executedBy;

    @Column(name = "filters_json", columnDefinition = "TEXT")
    private String filtersJson;

    @Column(name = "row_count", nullable = false)
    private long rowCount;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ReportExecutionLog() {}

    public ReportExecutionLog(UUID tenantId, String reportKey, String category, UUID executedBy,
                              String filtersJson, long rowCount, long durationMs, String status, String errorMessage) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.reportKey = reportKey;
        this.category = category;
        this.executedBy = executedBy;
        this.filtersJson = filtersJson;
        this.rowCount = rowCount;
        this.durationMs = durationMs;
        this.status = status;
        this.errorMessage = errorMessage;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getReportKey() { return reportKey; }
    public String getCategory() { return category; }
    public UUID getExecutedBy() { return executedBy; }
    public String getFiltersJson() { return filtersJson; }
    public long getRowCount() { return rowCount; }
    public long getDurationMs() { return durationMs; }
    public String getStatus() { return status; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getCreatedAt() { return createdAt; }
}
