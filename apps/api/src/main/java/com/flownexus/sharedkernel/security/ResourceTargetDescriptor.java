package com.flownexus.sharedkernel.security;

import java.util.UUID;

public record ResourceTargetDescriptor(
        UUID tenantId,
        UUID departmentId,
        UUID teamId,
        UUID businessUnitId,
        UUID branchId,
        UUID locationId,
        String resourceType,
        UUID resourceId,
        UUID requesterId,
        UUID assigneeId
) {
    public static ResourceTargetDescriptor forOrganization(UUID tenantId) {
        return new ResourceTargetDescriptor(tenantId, null, null, null, null, null, null, null, null, null);
    }

    public static ResourceTargetDescriptor forDepartment(UUID tenantId, UUID departmentId) {
        return new ResourceTargetDescriptor(tenantId, departmentId, null, null, null, null, null, null, null, null);
    }

    public static ResourceTargetDescriptor forTeam(UUID tenantId, UUID departmentId, UUID teamId) {
        return new ResourceTargetDescriptor(tenantId, departmentId, teamId, null, null, null, null, null, null, null);
    }

    public static ResourceTargetDescriptor forBusinessUnit(UUID tenantId, UUID businessUnitId) {
        return new ResourceTargetDescriptor(tenantId, null, null, businessUnitId, null, null, null, null, null, null);
    }

    public static ResourceTargetDescriptor forBranch(UUID tenantId, UUID branchId) {
        return new ResourceTargetDescriptor(tenantId, null, null, null, branchId, null, null, null, null, null);
    }

    public static ResourceTargetDescriptor forLocation(UUID tenantId, UUID locationId) {
        return new ResourceTargetDescriptor(tenantId, null, null, null, null, locationId, null, null, null, null);
    }

    public static ResourceTargetDescriptor forResource(UUID tenantId, String resourceType, UUID resourceId, UUID departmentId) {
        return new ResourceTargetDescriptor(tenantId, departmentId, null, null, null, null, resourceType, resourceId, null, null);
    }

    public static ResourceTargetDescriptor forInstance(UUID tenantId, UUID departmentId, UUID instanceId, UUID requesterId) {
        return new ResourceTargetDescriptor(tenantId, departmentId, null, null, null, null, "WORKFLOW_INSTANCE", instanceId, requesterId, null);
    }

    public static ResourceTargetDescriptor forTask(UUID tenantId, UUID departmentId, UUID taskId, UUID requesterId, UUID assigneeId) {
        return new ResourceTargetDescriptor(tenantId, departmentId, null, null, null, null, "WORKFLOW_TASK", taskId, requesterId, assigneeId);
    }
}
