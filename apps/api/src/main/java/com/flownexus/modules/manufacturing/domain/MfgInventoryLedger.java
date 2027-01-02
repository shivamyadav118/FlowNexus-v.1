package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_inventory_ledger")
public class MfgInventoryLedger {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "available_qty", nullable = false)
    private long availableQty;

    @Column(name = "reserved_qty", nullable = false)
    private long reservedQty;

    @Version
    private long version;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MfgInventoryLedger() {}

    public MfgInventoryLedger(UUID tenantId, UUID productId, long availableQty) {
        if (availableQty < 0) throw new IllegalArgumentException("availableQty cannot be negative");
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.productId = productId;
        this.availableQty = availableQty;
        this.reservedQty = 0L;
        this.updatedAt = Instant.now();
    }

    public void creditAvailable(long qty) {
        if (qty <= 0) throw new IllegalArgumentException("credit qty must be > 0");
        this.availableQty += qty;
        this.updatedAt = Instant.now();
    }

    public void reserve(long qty) {
        if (qty <= 0) throw new IllegalArgumentException("reserve qty must be > 0");
        if (this.availableQty < qty) {
            throw new IllegalStateException("Insufficient available stock for product " + productId);
        }
        this.availableQty -= qty;
        this.reservedQty += qty;
        this.updatedAt = Instant.now();
    }

    public void releaseReserved(long qty) {
        if (qty <= 0 || this.reservedQty < qty) {
            throw new IllegalStateException("Cannot release more than reserved stock.");
        }
        this.reservedQty -= qty;
        this.availableQty += qty;
        this.updatedAt = Instant.now();
    }

    public void consumeReserved(long qty) {
        if (qty <= 0 || this.reservedQty < qty) {
            throw new IllegalStateException("Cannot consume more than reserved stock.");
        }
        this.reservedQty -= qty;
        this.updatedAt = Instant.now();
    }

    public void writeOffAvailable(long qty) {
        if (qty <= 0 || this.availableQty < qty) {
            throw new IllegalStateException("Cannot write off more than available stock.");
        }
        this.availableQty -= qty;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getProductId() { return productId; }
    public long getAvailableQty() { return availableQty; }
    public long getReservedQty() { return reservedQty; }
    public long getVersion() { return version; }
    public Instant getUpdatedAt() { return updatedAt; }
}
