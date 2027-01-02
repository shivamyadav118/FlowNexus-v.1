package com.flownexus.modules.reportingexport.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "report_export_jobs")
public class ReportExportJob {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "report_definition_id")
    private UUID reportDefinitionId;

    @Column(name = "report_key", nullable = false, length = 96)
    private String reportKey;

    @Column(nullable = false, length = 48)
    private String category;

    @Column(name = "output_format", nullable = false, length = 16)
    private String outputFormat;

    @Column(name = "filters_json", columnDefinition = "TEXT")
    private String filtersJson;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(nullable = false, length = 24)
    private String status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount = 0;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 3;

    @Column(name = "locked_by", length = 128)
    private String lockedBy;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "row_count", nullable = false)
    private long rowCount = 0L;

    @Column(name = "file_name", length = 255)
    private String fileName;

    @Column(name = "content_type", length = 128)
    private String contentType;

    @Column(name = "byte_size")
    private Long byteSize;

    @Column(name = "storage_key", length = 512)
    private String storageKey;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "requester_roles", nullable = false, length = 255)
    private String requesterRoles = "ROLE_TENANT_EMPLOYEE";

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ReportExportJob() {}

    public ReportExportJob(UUID tenantId, UUID organizationId, UUID reportDefinitionId, String reportKey,
                           String category, String outputFormat, String filtersJson, String idempotencyKey,
                           UUID requestedBy, String requesterRoles) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.reportDefinitionId = reportDefinitionId;
        this.reportKey = reportKey;
        this.category = category;
        this.outputFormat = outputFormat.trim().toUpperCase();
        this.filtersJson = filtersJson;
        this.idempotencyKey = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
        this.status = "PENDING";
        this.requestedBy = requestedBy;
        this.requesterRoles = (requesterRoles == null || requesterRoles.isBlank()) ? "ROLE_TENANT_EMPLOYEE" : requesterRoles;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void claim(String workerId, Instant leaseExpiresAt) {
        this.status = "PROCESSING";
        this.attemptCount += 1;
        this.lockedBy = workerId;
        this.leaseExpiresAt = leaseExpiresAt;
        if (this.startedAt == null) {
            this.startedAt = Instant.now();
        }
        this.updatedAt = Instant.now();
    }

    public void markCompleted(long rowCount, String fileName, String contentType, long byteSize,
                              String storageKey, Instant expiresAt) {
        this.status = "COMPLETED";
        this.rowCount = rowCount;
        this.fileName = fileName;
        this.contentType = contentType;
        this.byteSize = byteSize;
        this.storageKey = storageKey;
        this.lockedBy = null;
        this.leaseExpiresAt = null;
        this.failureReason = null;
        this.completedAt = Instant.now();
        this.expiresAt = expiresAt;
        this.updatedAt = this.completedAt;
    }

    public void markFailedOrRetry(String reason) {
        String truncated = reason == null ? "Export failed" : (reason.length() > 1000 ? reason.substring(0, 1000) : reason);
        this.lockedBy = null;
        this.leaseExpiresAt = null;
        this.failureReason = truncated;
        this.status = (this.attemptCount >= this.maxAttempts) ? "FAILED" : "PENDING";
        this.updatedAt = Instant.now();
    }

    public void markExpired() {
        this.status = "EXPIRED";
        this.storageKey = null;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getReportDefinitionId() { return reportDefinitionId; }
    public String getReportKey() { return reportKey; }
    public String getCategory() { return category; }
    public String getOutputFormat() { return outputFormat; }
    public String getFiltersJson() { return filtersJson; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public int getMaxAttempts() { return maxAttempts; }
    public String getLockedBy() { return lockedBy; }
    public Instant getLeaseExpiresAt() { return leaseExpiresAt; }
    public long getRowCount() { return rowCount; }
    public String getFileName() { return fileName; }
    public String getContentType() { return contentType; }
    public Long getByteSize() { return byteSize; }
    public String getStorageKey() { return storageKey; }
    public String getFailureReason() { return failureReason; }
    public UUID getRequestedBy() { return requestedBy; }
    public String getRequesterRoles() { return requesterRoles; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
