package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_work_orders")
public class MfgWorkOrder {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "sales_order_id", nullable = false)
    private UUID salesOrderId;

    @Column(name = "saga_id", nullable = false)
    private UUID sagaId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(name = "target_qty", nullable = false)
    private long targetQty;

    @Column(name = "completed_qty", nullable = false)
    private long completedQty = 0L;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "is_rework", nullable = false)
    private boolean rework = false;

    @Column(name = "parent_work_order_id")
    private UUID parentWorkOrderId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MfgWorkOrder() {}

    public MfgWorkOrder(UUID tenantId, UUID salesOrderId, UUID sagaId, UUID productId,
                        UUID departmentId, UUID teamId, long targetQty, boolean rework, UUID parentWorkOrderId) {
        if (targetQty <= 0) throw new IllegalArgumentException("targetQty must be > 0");
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.salesOrderId = salesOrderId;
        this.sagaId = sagaId;
        this.productId = productId;
        this.departmentId = departmentId;
        this.teamId = teamId;
        this.targetQty = targetQty;
        this.completedQty = 0L;
        this.status = "SCHEDULED";
        this.rework = rework;
        this.parentWorkOrderId = parentWorkOrderId;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void start() {
        if (!"SCHEDULED".equals(this.status)) {
            throw new IllegalStateException("WorkOrder must be SCHEDULED to start.");
        }
        this.status = "IN_PROGRESS";
        this.updatedAt = Instant.now();
    }

    public void addCompletedQty(long goodQty) {
        this.completedQty += goodQty;
        if (this.completedQty >= this.targetQty) {
            this.status = "COMPLETED";
        }
        this.updatedAt = Instant.now();
    }

    public void cancel() {
        if ("COMPLETED".equals(this.status)) {
            throw new IllegalStateException("Cannot cancel a COMPLETED work order.");
        }
        this.status = "CANCELLED";
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getSalesOrderId() { return salesOrderId; }
    public UUID getSagaId() { return sagaId; }
    public UUID getProductId() { return productId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getTeamId() { return teamId; }
    public long getTargetQty() { return targetQty; }
    public long getCompletedQty() { return completedQty; }
    public String getStatus() { return status; }
    public boolean isRework() { return rework; }
    public UUID getParentWorkOrderId() { return parentWorkOrderId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
