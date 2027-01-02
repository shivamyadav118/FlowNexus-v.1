package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_sales_orders")
public class MfgSalesOrder {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "order_number", nullable = false, length = 64)
    private String orderNumber;

    @Column(name = "customer_name", nullable = false, length = 200)
    private String customerName;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "ordered_qty", nullable = false)
    private long orderedQty;

    @Column(name = "dispatched_qty", nullable = false)
    private long dispatchedQty = 0L;

    @Column(nullable = false, length = 40)
    private String status;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MfgSalesOrder() {}

    public MfgSalesOrder(UUID tenantId, UUID organizationId, String orderNumber, String customerName,
                         UUID productId, long orderedQty, String idempotencyKey, UUID createdBy) {
        if (orderedQty <= 0) throw new IllegalArgumentException("orderedQty must be > 0");
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.orderNumber = orderNumber.trim();
        this.customerName = customerName.trim();
        this.productId = productId;
        this.orderedQty = orderedQty;
        this.dispatchedQty = 0L;
        this.status = "SUBMITTED";
        this.idempotencyKey = (idempotencyKey == null || idempotencyKey.isBlank()) ? null : idempotencyKey.trim();
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void updateStatus(String status) {
        this.status = status;
        this.updatedAt = Instant.now();
    }

    public void recordDispatch(long qty) {
        if (qty <= 0 || this.dispatchedQty + qty > this.orderedQty) {
            throw new IllegalStateException("Dispatch quantity exceeds remaining sales order quantity.");
        }
        this.dispatchedQty += qty;
        this.status = (this.dispatchedQty == this.orderedQty) ? "COMPLETED" : "PARTIALLY_DISPATCHED";
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getOrderNumber() { return orderNumber; }
    public String getCustomerName() { return customerName; }
    public UUID getProductId() { return productId; }
    public long getOrderedQty() { return orderedQty; }
    public long getDispatchedQty() { return dispatchedQty; }
    public String getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
