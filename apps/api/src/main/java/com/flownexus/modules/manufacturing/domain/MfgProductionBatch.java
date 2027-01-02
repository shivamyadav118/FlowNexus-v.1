package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_production_batches")
public class MfgProductionBatch {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "work_order_id", nullable = false)
    private UUID workOrderId;

    @Column(name = "batch_number", nullable = false, length = 64)
    private String batchNumber;

    @Column(name = "input_qty", nullable = false)
    private long inputQty;

    @Column(name = "good_qty", nullable = false)
    private long goodQty;

    @Column(name = "scrap_qty", nullable = false)
    private long scrapQty;

    @Column(name = "rework_qty", nullable = false)
    private long reworkQty;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "qc_workflow_instance_id")
    private UUID qcWorkflowInstanceId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MfgProductionBatch() {}

    public MfgProductionBatch(UUID tenantId, UUID workOrderId, String batchNumber,
                              long inputQty, long goodQty, long scrapQty, long reworkQty) {
        if (inputQty <= 0 || goodQty < 0 || scrapQty < 0 || reworkQty < 0
                || inputQty != (goodQty + scrapQty + reworkQty)) {
            throw new IllegalArgumentException("Batch yield invariant violated: input_qty must equal good_qty + scrap_qty + rework_qty.");
        }
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.workOrderId = workOrderId;
        this.batchNumber = batchNumber.trim();
        this.inputQty = inputQty;
        this.goodQty = goodQty;
        this.scrapQty = scrapQty;
        this.reworkQty = reworkQty;
        this.status = "AWAITING_QC";
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void attachQcWorkflow(UUID workflowInstanceId) {
        this.qcWorkflowInstanceId = workflowInstanceId;
        this.updatedAt = Instant.now();
    }

    public void markQcOutcome(String outcome) {
        this.status = switch (outcome) {
            case "PASS" -> "QC_PASSED";
            case "REWORK" -> "REWORK_REQUIRED";
            case "FAIL" -> "QUARANTINED";
            default -> throw new IllegalArgumentException("Unsupported QC outcome: " + outcome);
        };
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getWorkOrderId() { return workOrderId; }
    public String getBatchNumber() { return batchNumber; }
    public long getInputQty() { return inputQty; }
    public long getGoodQty() { return goodQty; }
    public long getScrapQty() { return scrapQty; }
    public long getReworkQty() { return reworkQty; }
    public String getStatus() { return status; }
    public UUID getQcWorkflowInstanceId() { return qcWorkflowInstanceId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
