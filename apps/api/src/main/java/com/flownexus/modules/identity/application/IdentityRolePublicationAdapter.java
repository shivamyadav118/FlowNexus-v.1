package com.flownexus.modules.identity.application;

import com.flownexus.modules.identity.domain.Permission;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.RolePermission;
import com.flownexus.modules.identity.infrastructure.PermissionRepository;
import com.flownexus.modules.identity.infrastructure.RolePermissionRepository;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.sharedkernel.ai.RolePermissionPublicationPort;
import com.flownexus.sharedkernel.security.PrincipalScope;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Idempotently publishes approved AI-recommended custom tenant roles & least-privilege permissions.
 * Never auto-grants privileged admin permissions (RBAC_ROLE_MANAGE, ORG_EMPLOYEE_MANAGE).
 */
@Component
public class IdentityRolePublicationAdapter implements RolePermissionPublicationPort {

    private static final Set<String> BLOCKED_PRIVILEGED_PERMS = Set.of(
            "RBAC_ROLE_MANAGE",
            "ORG_EMPLOYEE_MANAGE",
            "OPERATION_CONFIG_MANAGE"
    );

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;

    public IdentityRolePublicationAdapter(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository
    ) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
    }

    @Override
    @Transactional
    public void publishRoles(UUID tenantId, UUID organizationId, UUID actorId, List<RoleSpec> roles) {
        if (roles == null || roles.isEmpty()) {
            return;
        }
        Instant now = Instant.now();
        for (RoleSpec spec : roles) {
            if (spec.roleCode() == null || spec.roleCode().isBlank()) {
                continue;
            }
            String cleanCode = spec.roleCode().trim().toUpperCase(Locale.ROOT);
            if (cleanCode.startsWith("ROLE_PLATFORM_") || cleanCode.startsWith("ROLE_TENANT_")) {
                continue; // Do not overwrite built-in system roles
            }
            Role role = roleRepository.findByTenantIdAndCode(tenantId, cleanCode).orElse(null);
            if (role == null) {
                String cleanName = (spec.name() == null || spec.name().isBlank()) ? cleanCode : spec.name().trim();
                String cleanDesc = spec.description() == null ? "AI-proposed tenant role" : spec.description().trim();
                role = roleRepository.save(new Role(
                        UUID.randomUUID(), tenantId, organizationId,
                        PrincipalScope.TENANT.name(), cleanCode, cleanName, cleanDesc, false, now
                ));
            }
            if (spec.permissionCodes() != null) {
                for (String permCode : spec.permissionCodes()) {
                    if (permCode == null || permCode.isBlank()) {
                        continue;
                    }
                    String normPerm = permCode.trim().toUpperCase(Locale.ROOT);
                    if (BLOCKED_PRIVILEGED_PERMS.contains(normPerm)) {
                        continue;
                    }
                    Permission perm = permissionRepository.findByCode(normPerm).orElse(null);
                    if (perm != null && PrincipalScope.TENANT.name().equals(perm.getScope())
                            && !rolePermissionRepository.existsByRoleIdAndPermissionId(role.getId(), perm.getId())) {
                        rolePermissionRepository.save(new RolePermission(UUID.randomUUID(), role.getId(), perm.getId()));
                    }
                }
            }
        }
    }
}
