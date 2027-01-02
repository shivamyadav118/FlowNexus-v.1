package com.flownexus.modules.identity.domain;

import com.flownexus.sharedkernel.security.ScopeType;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenant_user_role_scopes")
public class TenantUserRoleScope {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "tenant_user_role_id", nullable = false, updatable = false)
    private UUID tenantUserRoleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_status", nullable = false, length = 32)
    private ScopeStatus scopeStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type", length = 32)
    private ScopeType scopeType;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "team_id")
    private UUID teamId;

    @Column(name = "business_unit_id")
    private UUID businessUnitId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "location_id")
    private UUID locationId;

    @Column(name = "resource_type", length = 64)
    private String resourceType;

    @Column(name = "resource_id")
    private UUID resourceId;

    @Column(name = "backfill_source", length = 64)
    private String backfillSource;

    @Column(name = "granted_by")
    private UUID grantedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TenantUserRoleScope() {
    }

    private TenantUserRoleScope(
            UUID id, UUID tenantId, UUID tenantUserRoleId, ScopeStatus scopeStatus, ScopeType scopeType,
            UUID departmentId, UUID teamId, UUID businessUnitId, UUID branchId, UUID locationId,
            String resourceType, UUID resourceId, String backfillSource, UUID grantedBy, Instant createdAt
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.tenantUserRoleId = tenantUserRoleId;
        this.scopeStatus = scopeStatus;
        this.scopeType = scopeType;
        this.departmentId = departmentId;
        this.teamId = teamId;
        this.businessUnitId = businessUnitId;
        this.branchId = branchId;
        this.locationId = locationId;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.backfillSource = backfillSource;
        this.grantedBy = grantedBy;
        this.createdAt = createdAt;
    }

    public static TenantUserRoleScope organization(UUID tenantId, UUID roleAssignmentId, UUID grantedBy, Instant now) {
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.ORGANIZATION, null, null, null, null, null, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope department(UUID tenantId, UUID roleAssignmentId, UUID departmentId, UUID grantedBy, Instant now) {
        if (departmentId == null) {
            throw new IllegalArgumentException("departmentId is required for DEPARTMENT scope");
        }
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.DEPARTMENT, departmentId, null, null, null, null, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope team(UUID tenantId, UUID roleAssignmentId, UUID teamId, UUID grantedBy, Instant now) {
        if (teamId == null) {
            throw new IllegalArgumentException("teamId is required for TEAM scope");
        }
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.TEAM, null, teamId, null, null, null, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope businessUnit(UUID tenantId, UUID roleAssignmentId, UUID businessUnitId, UUID grantedBy, Instant now) {
        if (businessUnitId == null) {
            throw new IllegalArgumentException("businessUnitId is required for BUSINESS_UNIT scope");
        }
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.BUSINESS_UNIT, null, null, businessUnitId, null, null, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope branch(UUID tenantId, UUID roleAssignmentId, UUID branchId, UUID grantedBy, Instant now) {
        if (branchId == null) {
            throw new IllegalArgumentException("branchId is required for BRANCH scope");
        }
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.BRANCH, null, null, null, branchId, null, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope location(UUID tenantId, UUID roleAssignmentId, UUID locationId, UUID grantedBy, Instant now) {
        if (locationId == null) {
            throw new IllegalArgumentException("locationId is required for LOCATION scope");
        }
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.LOCATION, null, null, null, null, locationId, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope assignedOnly(UUID tenantId, UUID roleAssignmentId, UUID grantedBy, Instant now) {
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.ASSIGNED_ONLY, null, null, null, null, null, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope requesterOwned(UUID tenantId, UUID roleAssignmentId, UUID grantedBy, Instant now) {
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.REQUESTER_OWNED, null, null, null, null, null, null, null, null, grantedBy, now);
    }

    public static TenantUserRoleScope resource(UUID tenantId, UUID roleAssignmentId, String resourceType, UUID resourceId, UUID grantedBy, Instant now) {
        if (resourceType == null || resourceType.isBlank() || resourceId == null) {
            throw new IllegalArgumentException("resourceType and resourceId are required for RESOURCE scope");
        }
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.ACTIVE,
                ScopeType.RESOURCE, null, null, null, null, null, resourceType.trim().toUpperCase(), resourceId, null, grantedBy, now);
    }

    public static TenantUserRoleScope pendingReview(UUID tenantId, UUID roleAssignmentId, String backfillSource, UUID grantedBy, Instant now) {
        return new TenantUserRoleScope(UUID.randomUUID(), tenantId, roleAssignmentId, ScopeStatus.PENDING_SCOPE_REVIEW,
                null, null, null, null, null, null, null, null, backfillSource, grantedBy, now);
    }

    public boolean isActive() {
        return scopeStatus == ScopeStatus.ACTIVE;
    }

    public void revoke() {
        this.scopeStatus = ScopeStatus.REVOKED;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getTenantUserRoleId() { return tenantUserRoleId; }
    public ScopeStatus getScopeStatus() { return scopeStatus; }
    public ScopeType getScopeType() { return scopeType; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getTeamId() { return teamId; }
    public UUID getBusinessUnitId() { return businessUnitId; }
    public UUID getBranchId() { return branchId; }
    public UUID getLocationId() { return locationId; }
    public String getResourceType() { return resourceType; }
    public UUID getResourceId() { return resourceId; }
    public String getBackfillSource() { return backfillSource; }
    public UUID getGrantedBy() { return grantedBy; }
    public Instant getCreatedAt() { return createdAt; }
}
