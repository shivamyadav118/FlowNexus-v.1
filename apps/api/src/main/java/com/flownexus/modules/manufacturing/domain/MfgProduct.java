package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_products")
public class MfgProduct {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "product_type", nullable = false, length = 32)
    private String productType;

    @Column(name = "uom_code", nullable = false, length = 32)
    private String uomCode;

    @Column(name = "reorder_level", nullable = false)
    private long reorderLevel = 0L;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfgProduct() {}

    public MfgProduct(UUID tenantId, String sku, String name, String productType, String uomCode) {
        this(tenantId, sku, name, productType, uomCode, 0L);
    }

    public MfgProduct(UUID tenantId, String sku, String name, String productType, String uomCode, long reorderLevel) {
        if (reorderLevel < 0) {
            throw new IllegalArgumentException("reorderLevel must be >= 0");
        }
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.sku = sku.trim().toUpperCase();
        this.name = name.trim();
        this.productType = productType.trim().toUpperCase();
        this.uomCode = uomCode.trim().toUpperCase();
        this.reorderLevel = reorderLevel;
        this.active = true;
        this.createdAt = Instant.now();
    }

    public void update(String name, Long reorderLevel, Boolean active) {
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
        if (reorderLevel != null) {
            if (reorderLevel < 0) {
                throw new IllegalArgumentException("reorderLevel must be >= 0");
            }
            this.reorderLevel = reorderLevel;
        }
        if (active != null) {
            this.active = active;
        }
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getSku() { return sku; }
    public String getName() { return name; }
    public String getProductType() { return productType; }
    public String getUomCode() { return uomCode; }
    public long getReorderLevel() { return reorderLevel; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
