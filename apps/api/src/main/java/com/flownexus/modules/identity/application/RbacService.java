package com.flownexus.modules.identity.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.domain.Permission;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.RolePermission;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.domain.TenantUserRoleScope;
import com.flownexus.modules.identity.infrastructure.PermissionRepository;
import com.flownexus.modules.identity.infrastructure.RolePermissionRepository;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleScopeRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.CoreSecurityConfigChangedEvent;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class RbacService {

    private static final Set<String> RESERVED_SYSTEM_CODES = Set.of(
            RoleConstants.PLATFORM_SUPER_ADMIN,
            RoleConstants.TENANT_ORG_ADMIN,
            RoleConstants.TENANT_DEPT_MANAGER,
            RoleConstants.TENANT_EMPLOYEE
    );
    private static final Set<String> PRIVILEGED_PERMISSIONS = Set.of("RBAC_ROLE_MANAGE", "ORG_EMPLOYEE_MANAGE");

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final TenantUserRepository userRepository;
    private final TenantUserRoleRepository userRoleRepository;
    private final TenantUserRoleScopeRepository scopeRepository;
    private final IdentityUserService identityUserService;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public RbacService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository,
            TenantUserRepository userRepository,
            TenantUserRoleRepository userRoleRepository,
            TenantUserRoleScopeRepository scopeRepository,
            IdentityUserService identityUserService,
            AuthorizationEvaluator authorizationEvaluator,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher
    ) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.scopeRepository = scopeRepository;
        this.identityUserService = identityUserService;
        this.authorizationEvaluator = authorizationEvaluator;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public List<Permission> listTenantPermissions() {
        return permissionRepository.findByScope(PrincipalScope.TENANT.name());
    }

    @Transactional(readOnly = true)
    public List<Role> listAvailableRolesForTenant(UUID tenantId) {
        List<Role> combined = new ArrayList<>(roleRepository.findByScopeAndTenantIdIsNull(PrincipalScope.TENANT.name()));
        combined.addAll(roleRepository.findByTenantId(tenantId));
        return combined;
    }

    @Transactional
    public Role createCustomRole(
            UUID tenantId,
            UUID organizationId,
            String code,
            String name,
            String description,
            List<String> permissionCodes,
            AuthenticatedPrincipal actor
    ) {
        String normalizedCode = code.trim().toUpperCase(Locale.ROOT);
        if (normalizedCode.startsWith("ROLE_PLATFORM_") || RESERVED_SYSTEM_CODES.contains(normalizedCode)) {
            throw new IllegalArgumentException("Cannot create reserved or platform role code: " + normalizedCode);
        }
        if (roleRepository.findByTenantIdAndCode(tenantId, normalizedCode).isPresent()
                || roleRepository.findByScopeAndTenantIdIsNullAndCode(PrincipalScope.TENANT.name(), normalizedCode).isPresent()) {
            throw new IllegalStateException("Role code already exists: " + normalizedCode);
        }

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);

        Instant now = Instant.now();
        Role role = roleRepository.save(new Role(
                UUID.randomUUID(),
                tenantId,
                organizationId,
                PrincipalScope.TENANT.name(),
                normalizedCode,
                name.trim(),
                description,
                false,
                now
        ));

        if (permissionCodes != null) {
            for (String permCode : permissionCodes) {
                Permission perm = permissionRepository.findByCode(permCode.trim().toUpperCase(Locale.ROOT))
                        .orElseThrow(() -> new ResourceNotFoundException("Permission not found: " + permCode));
                if (!PrincipalScope.TENANT.name().equals(perm.getScope())) {
                    throw new IllegalArgumentException("Cannot assign non-tenant permission to a tenant role: " + perm.getCode());
                }
                if (!isOrgAdmin && PRIVILEGED_PERMISSIONS.contains(perm.getCode())) {
                    throw new AccessDeniedException("Only Organization Admin may include privileged permission: " + perm.getCode());
                }
                rolePermissionRepository.save(new RolePermission(UUID.randomUUID(), role.getId(), perm.getId()));
            }
        }

        auditService.recordTenantEvent(
                tenantId,
                organizationId,
                actor.actorId(),
                primaryRole(actor),
                "Role",
                role.getId().toString(),
                "CUSTOM_ROLE_CREATED",
                "RBAC_API",
                normalizedCode
        );

        eventPublisher.publishEvent(new CoreSecurityConfigChangedEvent(
                tenantId,
                organizationId,
                actor.actorId(),
                primaryRole(actor),
                "CUSTOM_ROLE_CREATED:" + normalizedCode
        ));

        return role;
    }

    @Transactional
    public TenantUserRole assignRoleToUser(
            UUID tenantId,
            UUID organizationId,
            UUID userId,
            String roleCode,
            UUID departmentId,
            AuthenticatedPrincipal actor
    ) {
        TenantUser user = userRepository.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        String normalizedCode = roleCode.trim().toUpperCase(Locale.ROOT);
        Role role = roleRepository.findByTenantIdAndCode(tenantId, normalizedCode)
                .or(() -> roleRepository.findByScopeAndTenantIdIsNullAndCode(PrincipalScope.TENANT.name(), normalizedCode))
                .orElseThrow(() -> new ResourceNotFoundException("Role not found: " + normalizedCode));

        if (!PrincipalScope.TENANT.name().equals(role.getScope())) {
            throw new AccessDeniedException("Platform roles cannot be assigned to tenant users");
        }

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        if (!isOrgAdmin && isPrivilegedRole(role)) {
            throw new AccessDeniedException("Only Organization Admin may assign Organization Admin or privileged management roles");
        }
        if (actor.actorId().equals(user.getId()) && !isOrgAdmin) {
            throw new AccessDeniedException("Users cannot modify their own role assignments");
        }
        if (!isOrgAdmin) {
            if (departmentId == null) {
                throw new AccessDeniedException("Non-admin role assignments require an explicit department scope");
            }
            authorizationEvaluator.requireAccess(
                    actor,
                    "RBAC_ROLE_MANAGE",
                    ResourceTargetDescriptor.forDepartment(tenantId, departmentId)
            );
        }

        Instant now = Instant.now();
        TenantUserRole assignment = userRoleRepository.save(new TenantUserRole(
                UUID.randomUUID(),
                tenantId,
                user.getId(),
                role.getCode(),
                role.getId(),
                departmentId,
                actor.actorId(),
                now
        ));

        if (RoleConstants.TENANT_ORG_ADMIN.equals(role.getCode())) {
            scopeRepository.save(TenantUserRoleScope.organization(tenantId, assignment.getId(), actor.actorId(), now));
        } else if (departmentId != null) {
            scopeRepository.save(TenantUserRoleScope.department(tenantId, assignment.getId(), departmentId, actor.actorId(), now));
        } else if (RoleConstants.TENANT_EMPLOYEE.equals(role.getCode())) {
            scopeRepository.save(TenantUserRoleScope.assignedOnly(tenantId, assignment.getId(), actor.actorId(), now));
            scopeRepository.save(TenantUserRoleScope.requesterOwned(tenantId, assignment.getId(), actor.actorId(), now));
        } else {
            scopeRepository.save(TenantUserRoleScope.pendingReview(tenantId, assignment.getId(), "RBAC_ASSIGN_NO_DEPT", actor.actorId(), now));
        }

        user.bumpTokenVersion(now);
        userRepository.save(user);
        identityUserService.revokeAllRefreshTokensForUser(user.getId(), "USER_ROLE_ASSIGNED");

        auditService.recordTenantEvent(
                tenantId,
                organizationId,
                actor.actorId(),
                primaryRole(actor),
                "TenantUserRole",
                assignment.getId().toString(),
                "ROLE_ASSIGNED",
                "RBAC_API",
                role.getCode()
        );

        return assignment;
    }

    private boolean isPrivilegedRole(Role role) {
        if (RoleConstants.TENANT_ORG_ADMIN.equals(role.getCode())
                || RoleConstants.TENANT_DEPT_MANAGER.equals(role.getCode())) {
            return true;
        }
        List<UUID> permIds = rolePermissionRepository.findByRoleId(role.getId()).stream()
                .map(RolePermission::getPermissionId)
                .toList();
        if (permIds.isEmpty()) {
            return false;
        }
        return permissionRepository.findAllById(permIds).stream()
                .map(Permission::getCode)
                .anyMatch(PRIVILEGED_PERMISSIONS::contains);
    }

    private String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().isEmpty() ? "UNKNOWN" : actor.roles().iterator().next();
    }
}
