package com.flownexus.modules.organization.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "invitations")
public class Invitation {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "normalized_email", nullable = false, updatable = false)
    private String normalizedEmail;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "team_id", nullable = false)
    private UUID teamId;

    @Column(name = "role_code", nullable = false)
    private String roleCode;

    @Column(name = "designation_id")
    private UUID designationId;

    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InvitationStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "invited_by", nullable = false, updatable = false)
    private UUID invitedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Invitation() {
    }

    public Invitation(UUID id, UUID tenantId, UUID organizationId, String normalizedEmail,
                      String displayName, UUID departmentId, UUID teamId, String roleCode,
                      String tokenHash, Instant expiresAt, UUID invitedBy, Instant now) {
        this(id, tenantId, organizationId, normalizedEmail, displayName, departmentId, teamId,
                roleCode, null, tokenHash, expiresAt, invitedBy, now);
    }

    public Invitation(UUID id, UUID tenantId, UUID organizationId, String normalizedEmail,
                      String displayName, UUID departmentId, UUID teamId, String roleCode,
                      UUID designationId, String tokenHash, Instant expiresAt, UUID invitedBy, Instant now) {
        this.id = id;
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.normalizedEmail = normalizedEmail;
        this.displayName = displayName;
        this.departmentId = departmentId;
        this.teamId = teamId;
        this.roleCode = roleCode;
        this.designationId = designationId;
        this.tokenHash = tokenHash;
        this.status = InvitationStatus.PENDING;
        this.expiresAt = expiresAt;
        this.invitedBy = invitedBy;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isPendingAndValid(Instant now) {
        return this.status == InvitationStatus.PENDING && now.isBefore(this.expiresAt);
    }

    public void accept(Instant now) {
        if (!isPendingAndValid(now)) {
            throw new IllegalStateException("Invitation is no longer valid");
        }
        this.status = InvitationStatus.ACCEPTED;
        this.acceptedAt = now;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        this.status = InvitationStatus.CANCELLED;
        this.updatedAt = now;
    }

    public void expire(Instant now) {
        this.status = InvitationStatus.EXPIRED;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getNormalizedEmail() { return normalizedEmail; }
    public String getDisplayName() { return displayName; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getTeamId() { return teamId; }
    public String getRoleCode() { return roleCode; }
    public UUID getDesignationId() { return designationId; }
    public String getTokenHash() { return tokenHash; }
    public InvitationStatus getStatus() { return status; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getAcceptedAt() { return acceptedAt; }
    public UUID getInvitedBy() { return invitedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
