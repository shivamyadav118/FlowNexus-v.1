package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_qc_inspections")
public class MfgQcInspection {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "work_order_id", nullable = false)
    private UUID workOrderId;

    @Column(name = "workflow_instance_id")
    private UUID workflowInstanceId;

    @Column(nullable = false, length = 24)
    private String outcome;

    @Column(name = "inspected_qty", nullable = false)
    private long inspectedQty;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Column(name = "inspected_by", nullable = false)
    private UUID inspectedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfgQcInspection() {}

    public MfgQcInspection(UUID tenantId, UUID batchId, UUID workOrderId, UUID workflowInstanceId,
                           String outcome, long inspectedQty, String notes, UUID inspectedBy) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.batchId = batchId;
        this.workOrderId = workOrderId;
        this.workflowInstanceId = workflowInstanceId;
        this.outcome = outcome.trim().toUpperCase();
        this.inspectedQty = inspectedQty;
        this.notes = notes;
        this.inspectedBy = inspectedBy;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getBatchId() { return batchId; }
    public UUID getWorkOrderId() { return workOrderId; }
    public UUID getWorkflowInstanceId() { return workflowInstanceId; }
    public String getOutcome() { return outcome; }
    public long getInspectedQty() { return inspectedQty; }
    public String getNotes() { return notes; }
    public UUID getInspectedBy() { return inspectedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
