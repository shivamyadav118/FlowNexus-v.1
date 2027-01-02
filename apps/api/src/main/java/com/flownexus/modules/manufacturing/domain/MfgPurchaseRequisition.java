package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_purchase_requisitions")
public class MfgPurchaseRequisition {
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

    @Column(name = "requested_qty", nullable = false)
    private long requestedQty;

    @Column(name = "received_qty", nullable = false)
    private long receivedQty = 0L;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "workflow_instance_id")
    private UUID workflowInstanceId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MfgPurchaseRequisition() {}

    public MfgPurchaseRequisition(UUID tenantId, UUID salesOrderId, UUID sagaId, UUID productId, long requestedQty) {
        if (requestedQty <= 0) throw new IllegalArgumentException("requestedQty must be > 0");
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.salesOrderId = salesOrderId;
        this.sagaId = sagaId;
        this.productId = productId;
        this.requestedQty = requestedQty;
        this.receivedQty = 0L;
        this.status = "OPEN";
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void attachWorkflowInstance(UUID workflowInstanceId) {
        this.workflowInstanceId = workflowInstanceId;
        this.updatedAt = Instant.now();
    }

    public void recordReceipt(long qty) {
        if (qty <= 0) throw new IllegalArgumentException("received qty must be > 0");
        this.receivedQty += qty;
        this.status = (this.receivedQty >= this.requestedQty) ? "RECEIVED" : "PARTIALLY_RECEIVED";
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getSalesOrderId() { return salesOrderId; }
    public UUID getSagaId() { return sagaId; }
    public UUID getProductId() { return productId; }
    public long getRequestedQty() { return requestedQty; }
    public long getReceivedQty() { return receivedQty; }
    public String getStatus() { return status; }
    public UUID getWorkflowInstanceId() { return workflowInstanceId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
