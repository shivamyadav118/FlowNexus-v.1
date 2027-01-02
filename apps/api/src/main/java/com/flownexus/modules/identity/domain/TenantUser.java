package com.flownexus.modules.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_users")
public class TenantUser {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "user_code", nullable = false, unique = true, updatable = false, length = 32)
    private String userCode;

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

    @Column(name = "primary_business_unit_id")
    private UUID primaryBusinessUnitId;

    @Column(name = "primary_branch_id")
    private UUID primaryBranchId;

    @Column(name = "primary_location_id")
    private UUID primaryLocationId;

    @Column(name = "designation_id")
    private UUID designationId;

    @Column(name = "token_version", nullable = false)
    private long tokenVersion;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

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
        this(id, tenantId, organizationId, generateUserCode(), normalizedEmail, passwordHash, displayName, status, now);
    }

    public TenantUser(
            UUID id,
            UUID tenantId,
            UUID organizationId,
            String userCode,
            String normalizedEmail,
            String passwordHash,
            String displayName,
            TenantUserStatus status,
            Instant now
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.userCode = userCode;
        this.normalizedEmail = normalizedEmail;
        this.passwordHash = passwordHash;
        this.displayName = displayName;
        this.status = status;
        this.tokenVersion = 1L;
        this.emailVerified = false;
        this.createdAt = now;
        this.updatedAt = now;
    }

    private static String generateUserCode() {
        StringBuilder sb = new StringBuilder("USR-");
        for (int i = 0; i < 10; i++) {
            sb.append(CODE_ALPHABET[RANDOM.nextInt(CODE_ALPHABET.length)]);
        }
        return sb.toString();
    }

    public void regenerateUserCode() {
        this.userCode = generateUserCode();
    }

    public static String normalizeUserCode(String rawUserCode) {
        return rawUserCode == null ? "" : rawUserCode.trim().toUpperCase(java.util.Locale.ROOT);
    }

    public void changePasswordHash(String passwordHash, Instant now) {
        this.passwordHash = passwordHash;
        this.tokenVersion += 1;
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

    public void applyPrimaryMembership(
            UUID departmentId,
            UUID teamId,
            UUID businessUnitId,
            UUID branchId,
            UUID locationId,
            Instant now
    ) {
        this.primaryDepartmentId = departmentId;
        this.primaryTeamId = teamId;
        this.primaryBusinessUnitId = businessUnitId;
        this.primaryBranchId = branchId;
        this.primaryLocationId = locationId;
        this.updatedAt = now == null ? Instant.now() : now;
    }

    public void updateDesignationId(UUID designationId, Instant now) {
        this.designationId = designationId;
        this.updatedAt = now == null ? Instant.now() : now;
    }

    public void markEmailVerified(Instant now) {
        this.emailVerified = true;
        if (this.emailVerifiedAt == null) {
            this.emailVerifiedAt = now;
        }
        this.updatedAt = now;
    }

    public void changeEmail(String newNormalizedEmail, Instant now) {
        this.normalizedEmail = newNormalizedEmail;
        this.emailVerified = false;
        this.emailVerifiedAt = null;
        this.tokenVersion += 1;
        this.updatedAt = now;
    }

    public void updateDisplayName(String displayName, Instant now) {
        if (displayName != null && !displayName.isBlank()) {
            this.displayName = displayName.trim();
            this.updatedAt = now;
        }
    }

    public boolean isEmailVerified() { return emailVerified; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getUserCode() { return userCode; }
    public String getNormalizedEmail() { return normalizedEmail; }
    public String getPasswordHash() { return passwordHash; }
    public String getDisplayName() { return displayName; }
    public TenantUserStatus getStatus() { return status; }
    public UUID getPrimaryDepartmentId() { return primaryDepartmentId; }
    public UUID getPrimaryTeamId() { return primaryTeamId; }
    public UUID getPrimaryBusinessUnitId() { return primaryBusinessUnitId; }
    public UUID getPrimaryBranchId() { return primaryBranchId; }
    public UUID getPrimaryLocationId() { return primaryLocationId; }
    public UUID getDesignationId() { return designationId; }
    public long getTokenVersion() { return tokenVersion; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
