package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_dispatch_orders")
public class MfgDispatchOrder {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "sales_order_id", nullable = false)
    private UUID salesOrderId;

    @Column(name = "finished_goods_lot_id", nullable = false)
    private UUID finishedGoodsLotId;

    @Column(name = "dispatch_qty", nullable = false)
    private long dispatchQty;

    @Column(name = "carrier_ref", length = 128)
    private String carrierRef;

    @Column(name = "dispatch_idempotency_key", nullable = false, length = 128)
    private String dispatchIdempotencyKey;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "dispatched_by", nullable = false)
    private UUID dispatchedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfgDispatchOrder() {}

    public MfgDispatchOrder(UUID tenantId, UUID salesOrderId, UUID finishedGoodsLotId, long dispatchQty,
                            String carrierRef, String dispatchIdempotencyKey, UUID dispatchedBy) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.salesOrderId = salesOrderId;
        this.finishedGoodsLotId = finishedGoodsLotId;
        this.dispatchQty = dispatchQty;
        this.carrierRef = carrierRef;
        this.dispatchIdempotencyKey = dispatchIdempotencyKey.trim();
        this.status = "DISPATCHED";
        this.dispatchedBy = dispatchedBy;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getSalesOrderId() { return salesOrderId; }
    public UUID getFinishedGoodsLotId() { return finishedGoodsLotId; }
    public long getDispatchQty() { return dispatchQty; }
    public String getCarrierRef() { return carrierRef; }
    public String getDispatchIdempotencyKey() { return dispatchIdempotencyKey; }
    public String getStatus() { return status; }
    public UUID getDispatchedBy() { return dispatchedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
