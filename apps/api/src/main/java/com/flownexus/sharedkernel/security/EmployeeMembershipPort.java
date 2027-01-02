package com.flownexus.sharedkernel.security;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Cross-module contract between organization and identity for employee membership reads and transfer updates (LLD-03).
 */
public interface EmployeeMembershipPort {

    Optional<EmployeeMembershipSnapshot> readSnapshot(UUID tenantId, UUID userId);

    EmployeeMembershipSnapshot lockEmployeeForTransfer(UUID tenantId, UUID userId);

    void applyPrimaryMembership(
            UUID tenantId,
            UUID userId,
            UUID departmentId,
            UUID teamId,
            UUID businessUnitId,
            UUID branchId,
            UUID locationId,
            Instant now
    );
}
