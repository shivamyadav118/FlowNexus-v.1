package com.flownexus.sharedkernel.security;

import java.util.UUID;

public interface OrganizationStatusPort {

    boolean isOrganizationActive(UUID tenantId);
}
