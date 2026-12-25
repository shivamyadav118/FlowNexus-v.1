package com.flownexus.sharedkernel.security;

import java.util.UUID;

public interface ResourceAuthorizationPort {

    String supportedResourceType();

    boolean existsInTenant(UUID tenantId, UUID resourceId);
}
