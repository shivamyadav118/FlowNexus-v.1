package com.flownexus.sharedkernel.security;

import java.util.UUID;

/**
 * Snapshot of an employee's current primary organizational membership (LLD-03).
 */
public record EmployeeMembershipSnapshot(
        UUID userId,
        UUID tenantId,
        boolean active,
        UUID primaryDepartmentId,
        UUID primaryTeamId,
        UUID primaryBusinessUnitId,
        UUID primaryBranchId,
        UUID primaryLocationId
) {
}
