package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_stock_reservations")
public class MfgStockReservation {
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

    @Column(name = "reserved_qty", nullable = false)
    private long reservedQty;

    @Column(name = "consumed_qty", nullable = false)
    private long consumedQty = 0L;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MfgStockReservation() {}

    public MfgStockReservation(UUID tenantId, UUID salesOrderId, UUID sagaId, UUID productId,
                               long reservedQty, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.salesOrderId = salesOrderId;
        this.sagaId = sagaId;
        this.productId = productId;
        this.reservedQty = reservedQty;
        this.consumedQty = 0L;
        this.status = "ACTIVE";
        this.expiresAt = expiresAt;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public long unconsumedQty() {
        return Math.max(0L, reservedQty - consumedQty);
    }

    public void consumeAll() {
        this.consumedQty = this.reservedQty;
        this.status = "CONSUMED";
        this.updatedAt = Instant.now();
    }

    public void release() {
        this.status = "RELEASED";
        this.updatedAt = Instant.now();
    }

    public void markExpired() {
        this.status = "EXPIRED";
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getSalesOrderId() { return salesOrderId; }
    public UUID getSagaId() { return sagaId; }
    public UUID getProductId() { return productId; }
    public long getReservedQty() { return reservedQty; }
    public long getConsumedQty() { return consumedQty; }
    public String getStatus() { return status; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
