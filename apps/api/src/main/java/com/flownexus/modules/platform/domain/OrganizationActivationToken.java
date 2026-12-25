package com.flownexus.modules.platform.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "organization_activation_tokens")
public class OrganizationActivationToken {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "normalized_email", nullable = false, length = 255)
    private String normalizedEmail;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Column(name = "token_hash", nullable = false, unique = true, length = 128)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrganizationActivationTokenStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "created_by_platform_account_id", nullable = false, updatable = false)
    private UUID createdByPlatformAccountId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OrganizationActivationToken() {
    }

    public OrganizationActivationToken(
            UUID id,
            UUID tenantId,
            UUID organizationId,
            String normalizedEmail,
            String displayName,
            String tokenHash,
            Instant expiresAt,
            UUID createdByPlatformAccountId,
            Instant createdAt
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.normalizedEmail = normalizedEmail;
        this.displayName = displayName;
        this.tokenHash = tokenHash;
        this.status = OrganizationActivationTokenStatus.PENDING;
        this.expiresAt = expiresAt;
        this.createdByPlatformAccountId = createdByPlatformAccountId;
        this.createdAt = createdAt;
    }

    public boolean isPendingAndValid(Instant now) {
        return this.status == OrganizationActivationTokenStatus.PENDING && this.expiresAt.isAfter(now);
    }

    public void markUsed(Instant now) {
        if (!isPendingAndValid(now)) {
            throw new IllegalStateException("Activation token is no longer valid");
        }
        this.status = OrganizationActivationTokenStatus.USED;
        this.usedAt = now;
    }

    public void revoke() {
        if (this.status == OrganizationActivationTokenStatus.PENDING) {
            this.status = OrganizationActivationTokenStatus.REVOKED;
        }
    }

    public void expire() {
        if (this.status == OrganizationActivationTokenStatus.PENDING) {
            this.status = OrganizationActivationTokenStatus.EXPIRED;
        }
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getNormalizedEmail() { return normalizedEmail; }
    public String getDisplayName() { return displayName; }
    public String getTokenHash() { return tokenHash; }
    public OrganizationActivationTokenStatus getStatus() { return status; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getUsedAt() { return usedAt; }
    public UUID getCreatedByPlatformAccountId() { return createdByPlatformAccountId; }
    public Instant getCreatedAt() { return createdAt; }
}
