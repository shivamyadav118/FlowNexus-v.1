package com.flownexus.modules.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_user_roles")
public class TenantUserRole {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "role_code", nullable = false, updatable = false)
    private String roleCode;

    @Column(name = "role_id")
    private UUID roleId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "granted_by")
    private UUID grantedBy;

    @Column(name = "granted_at")
    private Instant grantedAt;

    protected TenantUserRole() {
    }

    public TenantUserRole(UUID id, UUID tenantId, UUID userId, String roleCode) {
        this(id, tenantId, userId, roleCode, null, null, null, null);
    }

    public TenantUserRole(
            UUID id,
            UUID tenantId,
            UUID userId,
            String roleCode,
            UUID roleId,
            UUID departmentId,
            UUID grantedBy,
            Instant grantedAt
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.userId = userId;
        this.roleCode = roleCode;
        this.roleId = roleId;
        this.departmentId = departmentId;
        this.grantedBy = grantedBy;
        this.grantedAt = grantedAt;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public String getRoleCode() { return roleCode; }
    public UUID getRoleId() { return roleId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getGrantedBy() { return grantedBy; }
    public Instant getGrantedAt() { return grantedAt; }
}
