package com.flownexus.modules.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_users")
public class TenantUser {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "normalized_email", nullable = false)
    private String normalizedEmail;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TenantUserStatus status;

    @Column(name = "primary_department_id")
    private UUID primaryDepartmentId;

    @Column(name = "primary_team_id")
    private UUID primaryTeamId;

    @Column(name = "token_version", nullable = false)
    private long tokenVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TenantUser() {
    }

    public TenantUser(
            UUID id,
            UUID tenantId,
            UUID organizationId,
            String normalizedEmail,
            String passwordHash,
            String displayName,
            TenantUserStatus status,
            Instant now
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.normalizedEmail = normalizedEmail;
        this.passwordHash = passwordHash;
        this.displayName = displayName;
        this.status = status;
        this.tokenVersion = 1L;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return this.status == TenantUserStatus.ACTIVE;
    }

    public void deactivate(Instant now) {
        this.status = TenantUserStatus.DEACTIVATED;
        this.tokenVersion += 1;
        this.updatedAt = now;
    }

    public void reactivate(Instant now) {
        this.status = TenantUserStatus.ACTIVE;
        this.updatedAt = now;
    }

    public void bumpTokenVersion(Instant now) {
        this.tokenVersion += 1;
        this.updatedAt = now;
    }

    public void setPrimaryMembership(UUID departmentId, UUID teamId, Instant now) {
        this.primaryDepartmentId = departmentId;
        this.primaryTeamId = teamId;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getNormalizedEmail() { return normalizedEmail; }
    public String getPasswordHash() { return passwordHash; }
    public String getDisplayName() { return displayName; }
    public TenantUserStatus getStatus() { return status; }
    public UUID getPrimaryDepartmentId() { return primaryDepartmentId; }
    public UUID getPrimaryTeamId() { return primaryTeamId; }
    public long getTokenVersion() { return tokenVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
