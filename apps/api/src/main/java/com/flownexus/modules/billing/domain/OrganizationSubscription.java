package com.flownexus.modules.billing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "organization_subscriptions")
public class OrganizationSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, unique = true)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, unique = true)
    private UUID organizationId;

    @Column(name = "plan_code", nullable = false)
    private String planCode = "UNCONFIGURED";

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_status", nullable = false)
    private BillingStatus billingStatus = BillingStatus.PENDING_COMMERCIAL_MODEL;

    @Column(name = "external_customer_ref")
    private String externalCustomerRef;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected OrganizationSubscription() {}

    public OrganizationSubscription(UUID tenantId, UUID organizationId) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
    }

    public void configure(String planCode, BillingStatus billingStatus, String externalCustomerRef) {
        this.planCode = (planCode != null && !planCode.isBlank()) ? planCode.trim() : "UNCONFIGURED";
        this.billingStatus = billingStatus != null ? billingStatus : BillingStatus.PENDING_COMMERCIAL_MODEL;
        this.externalCustomerRef = externalCustomerRef;
        this.updatedAt = Instant.now();
    }

    public UUID getId()                     { return id; }
    public UUID getTenantId()               { return tenantId; }
    public UUID getOrganizationId()         { return organizationId; }
    public String getPlanCode()             { return planCode; }
    public BillingStatus getBillingStatus() { return billingStatus; }
    public String getExternalCustomerRef()  { return externalCustomerRef; }
    public Instant getCreatedAt()           { return createdAt; }
    public Instant getUpdatedAt()           { return updatedAt; }
}
