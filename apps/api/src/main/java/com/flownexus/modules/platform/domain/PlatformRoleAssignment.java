package com.flownexus.modules.platform.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "platform_role_assignments")
public class PlatformRoleAssignment {

    @Id
    private UUID id;

    @Column(name = "platform_account_id", nullable = false)
    private UUID platformAccountId;

    @Column(name = "role_code", nullable = false)
    private String roleCode;

    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt;

    protected PlatformRoleAssignment() {
    }

    public PlatformRoleAssignment(UUID id, UUID platformAccountId, String roleCode, Instant grantedAt) {
        this.id = id;
        this.platformAccountId = platformAccountId;
        this.roleCode = roleCode;
        this.grantedAt = grantedAt;
    }

    public UUID getId() { return id; }
    public UUID getPlatformAccountId() { return platformAccountId; }
    public String getRoleCode() { return roleCode; }
    public Instant getGrantedAt() { return grantedAt; }
}
