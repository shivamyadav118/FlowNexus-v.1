package com.flownexus.modules.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "role_permissions")
public class RolePermission {

    @Id
    private UUID id;

    @Column(name = "role_id", nullable = false)
    private UUID roleId;

    @Column(name = "permission_id", nullable = false)
    private UUID permissionId;

    protected RolePermission() {
    }

    public RolePermission(UUID id, UUID roleId, UUID permissionId) {
        this.id = id;
        this.roleId = roleId;
        this.permissionId = permissionId;
    }

    public UUID getId() { return id; }
    public UUID getRoleId() { return roleId; }
    public UUID getPermissionId() { return permissionId; }
}
