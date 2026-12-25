package com.flownexus.sharedkernel.security;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface EmployeeDesignationPort {

    Optional<EmployeeDesignationSnapshot> readEmployeeDesignationSnapshot(UUID tenantId, UUID userId);

    EmployeeDesignationSnapshot lockEmployeeForDesignationUpdate(UUID tenantId, UUID userId);

    void applyDesignationPointer(UUID tenantId, UUID userId, UUID newDesignationId, Instant now);

    boolean existsActiveEmployeeWithDesignation(UUID tenantId, UUID designationId);
}
