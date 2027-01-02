package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_goods_receipts")
public class MfgGoodsReceipt {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "purchase_requisition_id", nullable = false)
    private UUID purchaseRequisitionId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "received_qty", nullable = false)
    private long receivedQty;

    @Column(name = "receipt_reference_no", nullable = false, length = 128)
    private String receiptReferenceNo;

    @Column(name = "lot_number", length = 64)
    private String lotNumber;

    @Column(name = "received_by", nullable = false)
    private UUID receivedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfgGoodsReceipt() {}

    public MfgGoodsReceipt(UUID tenantId, UUID purchaseRequisitionId, UUID productId, long receivedQty,
                           String receiptReferenceNo, String lotNumber, UUID receivedBy) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.purchaseRequisitionId = purchaseRequisitionId;
        this.productId = productId;
        this.receivedQty = receivedQty;
        this.receiptReferenceNo = receiptReferenceNo.trim();
        this.lotNumber = lotNumber;
        this.receivedBy = receivedBy;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getPurchaseRequisitionId() { return purchaseRequisitionId; }
    public UUID getProductId() { return productId; }
    public long getReceivedQty() { return receivedQty; }
    public String getReceiptReferenceNo() { return receiptReferenceNo; }
    public String getLotNumber() { return lotNumber; }
    public UUID getReceivedBy() { return receivedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
