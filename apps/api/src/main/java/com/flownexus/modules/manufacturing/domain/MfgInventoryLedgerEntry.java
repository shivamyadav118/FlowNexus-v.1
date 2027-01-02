package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_inventory_ledger_entries")
public class MfgInventoryLedgerEntry {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "entry_type", nullable = false, length = 40)
    private String entryType;

    @Column(name = "qty_delta", nullable = false)
    private long qtyDelta;

    @Column(name = "reference_type", nullable = false, length = 48)
    private String referenceType;

    @Column(name = "reference_id", nullable = false)
    private UUID referenceId;

    @Column(name = "lot_number", length = 64)
    private String lotNumber;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfgInventoryLedgerEntry() {}

    public MfgInventoryLedgerEntry(UUID tenantId, UUID productId, String entryType, long qtyDelta,
                                   String referenceType, UUID referenceId, String lotNumber, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.productId = productId;
        this.entryType = entryType;
        this.qtyDelta = qtyDelta;
        this.referenceType = referenceType;
        this.referenceId = referenceId;
        this.lotNumber = lotNumber;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getProductId() { return productId; }
    public String getEntryType() { return entryType; }
    public long getQtyDelta() { return qtyDelta; }
    public String getReferenceType() { return referenceType; }
    public UUID getReferenceId() { return referenceId; }
    public String getLotNumber() { return lotNumber; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
