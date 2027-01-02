package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_boms")
public class MfgBomItem {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "finished_product_id", nullable = false)
    private UUID finishedProductId;

    @Column(name = "component_product_id", nullable = false)
    private UUID componentProductId;

    @Column(name = "qty_per_unit", nullable = false)
    private long qtyPerUnit;

    @Column(nullable = false)
    private int version = 1;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfgBomItem() {}

    public MfgBomItem(UUID tenantId, UUID finishedProductId, UUID componentProductId, long qtyPerUnit, int version) {
        if (qtyPerUnit <= 0) throw new IllegalArgumentException("qtyPerUnit must be > 0");
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.finishedProductId = finishedProductId;
        this.componentProductId = componentProductId;
        this.qtyPerUnit = qtyPerUnit;
        this.version = Math.max(1, version);
        this.active = true;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getFinishedProductId() { return finishedProductId; }
    public UUID getComponentProductId() { return componentProductId; }
    public long getQtyPerUnit() { return qtyPerUnit; }
    public int getVersion() { return version; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
