package com.flownexus.sharedkernel.security;

import java.util.UUID;

public record EmployeeDesignationSnapshot(
        UUID userId,
        UUID tenantId,
        UUID primaryDepartmentId,
        UUID currentDesignationId,
        boolean active
) {}
