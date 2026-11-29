package com.flownexus.modules.organization.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "organization_settings")
public class OrganizationSettings {

    @Id
    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, unique = true)
    private UUID organizationId;

    @Column(name = "invitation_expiry_hours", nullable = false)
    private int invitationExpiryHours;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OrganizationSettings() {
    }

    public OrganizationSettings(UUID tenantId, UUID organizationId, int invitationExpiryHours, Instant updatedAt) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.invitationExpiryHours = invitationExpiryHours;
        this.updatedAt = updatedAt;
    }

    public void updateInvitationExpiryHours(int hours, Instant now) {
        if (hours < 1 || hours > 720) {
            throw new IllegalArgumentException("Invitation expiry hours must be between 1 and 720");
        }
        this.invitationExpiryHours = hours;
        this.updatedAt = now;
    }

    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public int getInvitationExpiryHours() { return invitationExpiryHours; }
    public Instant getUpdatedAt() { return updatedAt; }
}
