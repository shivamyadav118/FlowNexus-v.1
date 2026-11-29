package com.flownexus.modules.platform.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "support_access_sessions")
public class SupportAccessSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "requested_by_platform_account_id", nullable = false)
    private UUID requestedByPlatformAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "access_mode", nullable = false)
    private SupportAccessMode accessMode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SupportAccessStatus status;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "incident_reference")
    private String incidentReference;

    @Column(name = "approved_by_org_admin_id")
    private UUID approvedByOrgAdminId;

    @Column(name = "audit_reviewed_by")
    private UUID auditReviewedBy;

    @Column(name = "audit_reviewed_at")
    private Instant auditReviewedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected SupportAccessSession() {}

    public SupportAccessSession(UUID tenantId, UUID organizationId, UUID requestedByPlatformAccountId,
                                SupportAccessMode accessMode, SupportAccessStatus status,
                                String reason, String incidentReference, Instant expiresAt) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.requestedByPlatformAccountId = requestedByPlatformAccountId;
        this.accessMode = accessMode;
        this.status = status;
        this.reason = reason;
        this.incidentReference = incidentReference;
        this.expiresAt = expiresAt;
    }

    public void approveByOrgAdmin(UUID orgAdminId) {
        if (this.status != SupportAccessStatus.PENDING_ORG_APPROVAL) {
            throw new IllegalStateException("Support session is not pending approval.");
        }
        this.status = SupportAccessStatus.ACTIVE;
        this.approvedByOrgAdminId = orgAdminId;
    }

    public void revoke() {
        if (this.status == SupportAccessStatus.PENDING_ORG_APPROVAL || this.status == SupportAccessStatus.ACTIVE) {
            this.status = SupportAccessStatus.REVOKED;
        }
    }

    public void markAuditReviewed(UUID reviewerId) {
        this.auditReviewedBy = reviewerId;
        this.auditReviewedAt = Instant.now();
    }

    public boolean isUsableAt(Instant now) {
        return this.status == SupportAccessStatus.ACTIVE && now.isBefore(this.expiresAt);
    }

    public UUID getId()                             { return id; }
    public UUID getTenantId()                       { return tenantId; }
    public UUID getOrganizationId()                 { return organizationId; }
    public UUID getRequestedByPlatformAccountId()   { return requestedByPlatformAccountId; }
    public SupportAccessMode getAccessMode()        { return accessMode; }
    public SupportAccessStatus getStatus()          { return status; }
    public String getReason()                       { return reason; }
    public String getIncidentReference()            { return incidentReference; }
    public UUID getApprovedByOrgAdminId()           { return approvedByOrgAdminId; }
    public UUID getAuditReviewedBy()                { return auditReviewedBy; }
    public Instant getAuditReviewedAt()             { return auditReviewedAt; }
    public Instant getExpiresAt()                   { return expiresAt; }
    public Instant getCreatedAt()                   { return createdAt; }
}
