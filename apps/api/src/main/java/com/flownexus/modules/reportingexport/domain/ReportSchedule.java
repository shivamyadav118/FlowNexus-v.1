package com.flownexus.modules.reportingexport.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "report_schedules")
public class ReportSchedule {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "report_definition_id", nullable = false)
    private UUID reportDefinitionId;

    @Column(nullable = false, length = 24)
    private String frequency;

    @Column(nullable = false, length = 64)
    private String timezone = "UTC";

    @Column(name = "output_format", nullable = false, length = 16)
    private String outputFormat = "CSV";

    @Column(name = "recipient_emails_json", nullable = false, columnDefinition = "TEXT")
    private String recipientEmailsJson;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "next_run_at")
    private Instant nextRunAt;

    @Column(name = "last_status", length = 24)
    private String lastStatus;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ReportSchedule() {}

    public ReportSchedule(UUID tenantId, UUID reportDefinitionId, String frequency, String timezone,
                          String outputFormat, String recipientEmailsJson, UUID ownerId, Instant nextRunAt) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.reportDefinitionId = reportDefinitionId;
        this.frequency = frequency.trim().toUpperCase();
        this.timezone = (timezone == null || timezone.isBlank()) ? "UTC" : timezone.trim();
        this.outputFormat = (outputFormat == null || outputFormat.isBlank()) ? "CSV" : outputFormat.trim().toUpperCase();
        this.recipientEmailsJson = recipientEmailsJson;
        this.active = true;
        this.ownerId = ownerId;
        this.nextRunAt = nextRunAt;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void markRun(String status, String error, Instant nextRunAt) {
        this.lastRunAt = Instant.now();
        this.lastStatus = status;
        this.lastError = error;
        this.nextRunAt = nextRunAt;
        this.updatedAt = this.lastRunAt;
    }

    public void setActive(boolean active) {
        this.active = active;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getReportDefinitionId() { return reportDefinitionId; }
    public String getFrequency() { return frequency; }
    public String getTimezone() { return timezone; }
    public String getOutputFormat() { return outputFormat; }
    public String getRecipientEmailsJson() { return recipientEmailsJson; }
    public boolean isActive() { return active; }
    public UUID getOwnerId() { return ownerId; }
    public Instant getLastRunAt() { return lastRunAt; }
    public Instant getNextRunAt() { return nextRunAt; }
    public String getLastStatus() { return lastStatus; }
    public String getLastError() { return lastError; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
