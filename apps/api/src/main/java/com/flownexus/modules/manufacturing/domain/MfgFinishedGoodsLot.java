package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_finished_goods_lots")
public class MfgFinishedGoodsLot {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "work_order_id", nullable = false)
    private UUID workOrderId;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "qc_inspection_id", nullable = false)
    private UUID qcInspectionId;

    @Column(name = "lot_number", nullable = false, length = 64)
    private String lotNumber;

    @Column(name = "raw_material_lots_json", columnDefinition = "TEXT")
    private String rawMaterialLotsJson;

    @Column(name = "available_qty", nullable = false)
    private long availableQty;

    @Column(name = "dispatched_qty", nullable = false)
    private long dispatchedQty = 0L;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfgFinishedGoodsLot() {}

    public MfgFinishedGoodsLot(UUID tenantId, UUID productId, UUID workOrderId, UUID batchId, UUID qcInspectionId,
                               String lotNumber, String rawMaterialLotsJson, long availableQty) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.productId = productId;
        this.workOrderId = workOrderId;
        this.batchId = batchId;
        this.qcInspectionId = qcInspectionId;
        this.lotNumber = lotNumber.trim();
        this.rawMaterialLotsJson = rawMaterialLotsJson;
        this.availableQty = availableQty;
        this.dispatchedQty = 0L;
        this.status = "READY_FOR_DISPATCH";
        this.createdAt = Instant.now();
    }

    public void dispatch(long qty) {
        if (qty <= 0 || this.availableQty < qty) {
            throw new IllegalStateException("Insufficient finished goods quantity in lot " + lotNumber);
        }
        this.availableQty -= qty;
        this.dispatchedQty += qty;
        if (this.availableQty == 0L) {
            this.status = "DISPATCHED";
        }
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getProductId() { return productId; }
    public UUID getWorkOrderId() { return workOrderId; }
    public UUID getBatchId() { return batchId; }
    public UUID getQcInspectionId() { return qcInspectionId; }
    public String getLotNumber() { return lotNumber; }
    public String getRawMaterialLotsJson() { return rawMaterialLotsJson; }
    public long getAvailableQty() { return availableQty; }
    public long getDispatchedQty() { return dispatchedQty; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
