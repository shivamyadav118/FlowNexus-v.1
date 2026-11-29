package com.flownexus.modules.billing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "billing_invoices")
public class BillingInvoice {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "invoice_number", nullable = false)
    private String invoiceNumber;

    @Column(name = "period_start", nullable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false)
    private Instant periodEnd;

    @Column(nullable = false)
    private String currency = "USD";

    @Column(nullable = false)
    private String status = "DRAFT";

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected BillingInvoice() {}

    public UUID getId()             { return id; }
    public UUID getTenantId()       { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getInvoiceNumber(){ return invoiceNumber; }
    public Instant getPeriodStart() { return periodStart; }
    public Instant getPeriodEnd()   { return periodEnd; }
    public String getCurrency()     { return currency; }
    public String getStatus()       { return status; }
    public Instant getCreatedAt()   { return createdAt; }
}
