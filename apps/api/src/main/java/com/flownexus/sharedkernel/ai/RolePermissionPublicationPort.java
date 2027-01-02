package com.flownexus.sharedkernel.ai;

import java.util.List;
import java.util.UUID;

/**
 * Port allowing AI Configurator to publish approved custom tenant roles and non-privileged permissions
 * into the identity module without crossing module infrastructure boundaries.
 */
public interface RolePermissionPublicationPort {

    record RoleSpec(
            String roleCode,
            String name,
            String description,
            List<String> permissionCodes
    ) {}

    void publishRoles(UUID tenantId, UUID organizationId, UUID actorId, List<RoleSpec> roles);
}
