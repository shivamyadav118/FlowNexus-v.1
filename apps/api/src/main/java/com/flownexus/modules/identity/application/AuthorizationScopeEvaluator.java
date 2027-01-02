package com.flownexus.modules.identity.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.domain.Permission;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.RolePermission;
import com.flownexus.modules.identity.domain.ScopeStatus;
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
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.ResourceAuthorizationPort;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.ScopeType;
import com.flownexus.sharedkernel.security.TenantContext;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AuthorizationScopeEvaluator implements AuthorizationEvaluator {

    private final TenantUserRepository userRepository;
    private final TenantUserRoleRepository userRoleRepository;
    private final TenantUserRoleScopeRepository scopeRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final PermissionRepository permissionRepository;
    private final AuditService auditService;
    private final Map<String, ResourceAuthorizationPort> resourcePorts;

    public AuthorizationScopeEvaluator(
            TenantUserRepository userRepository,
            TenantUserRoleRepository userRoleRepository,
            TenantUserRoleScopeRepository scopeRepository,
            RoleRepository roleRepository,
            RolePermissionRepository rolePermissionRepository,
            PermissionRepository permissionRepository,
            AuditService auditService,
            List<ResourceAuthorizationPort> resourceAuthorizationPorts
    ) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.scopeRepository = scopeRepository;
        this.roleRepository = roleRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.permissionRepository = permissionRepository;
        this.auditService = auditService;
        this.resourcePorts = resourceAuthorizationPorts.stream()
                .collect(Collectors.toMap(
                        p -> p.supportedResourceType().trim().toUpperCase(),
                        Function.identity(),
                        (a, b) -> {
                            throw new IllegalStateException("Duplicate ResourceAuthorizationPort for type: " + a.supportedResourceType());
                        }
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public void requireAccess(AuthenticatedPrincipal principal, String requiredPermission, ResourceTargetDescriptor target) {
        UUID contextTenantId = TenantContext.requireTenantId();
        if (!hasAccessInternal(contextTenantId, principal, requiredPermission, target, true)) {
            throw new AccessDeniedException("Access denied for permission " + requiredPermission);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAccess(AuthenticatedPrincipal principal, String requiredPermission, ResourceTargetDescriptor target) {
        UUID contextTenantId = TenantContext.requireTenantId();
        return hasAccessInternal(contextTenantId, principal, requiredPermission, target, false);
    }

    @Override
    @Transactional(readOnly = true)
    public void requireAccessInTenant(
            UUID expectedTenantId,
            AuthenticatedPrincipal principal,
            String requiredPermission,
            ResourceTargetDescriptor target
    ) {
        if (!hasAccessInTenant(expectedTenantId, principal, requiredPermission, target, true)) {
            throw new AccessDeniedException("Access denied for permission " + requiredPermission);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAccessInTenant(
            UUID expectedTenantId,
            AuthenticatedPrincipal principal,
            String requiredPermission,
            ResourceTargetDescriptor target
    ) {
        return hasAccessInTenant(expectedTenantId, principal, requiredPermission, target, false);
    }

    private boolean hasAccessInTenant(
            UUID expectedTenantId,
            AuthenticatedPrincipal principal,
            String requiredPermission,
            ResourceTargetDescriptor target,
            boolean auditOnDeny
    ) {
        if (expectedTenantId == null) {
            return false;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedPrincipal callerPrincipal) {
            if (!callerPrincipal.isTenant() || !expectedTenantId.equals(callerPrincipal.tenantId())) {
                return false;
            }
        }
        return hasAccessInternal(expectedTenantId, principal, requiredPermission, target, auditOnDeny);
    }

    private boolean hasAccessInternal(
            UUID contextTenantId,
            AuthenticatedPrincipal principal,
            String requiredPermission,
            ResourceTargetDescriptor target,
            boolean auditOnDeny
    ) {
        if (principal == null || !principal.isTenant() || principal.tenantId() == null) {
            return false;
        }
        if (!principal.tenantId().equals(contextTenantId)) {
            return false;
        }
        if (target == null || target.tenantId() == null || !target.tenantId().equals(contextTenantId)) {
            throw new ResourceNotFoundException("Resource not found");
        }

        Optional<TenantUser> userOpt = userRepository.findByIdAndTenantId(principal.actorId(), contextTenantId)
                .filter(TenantUser::isActive);
        if (userOpt.isEmpty()) {
            return false;
        }

        List<TenantUserRole> assignments = userRoleRepository.findByTenantIdAndUserId(contextTenantId, principal.actorId());
        if (assignments.isEmpty()) {
            recordDenied(auditOnDeny, userOpt.get(), requiredPermission, "NO_ROLE_ASSIGNMENTS");
            return false;
        }

        List<UUID> assignmentIds = assignments.stream().map(TenantUserRole::getId).toList();
        Map<UUID, List<TenantUserRoleScope>> activeScopesByAssignment = scopeRepository
                .findByTenantIdAndTenantUserRoleIdInAndScopeStatus(contextTenantId, assignmentIds, ScopeStatus.ACTIVE)
                .stream()
                .collect(Collectors.groupingBy(TenantUserRoleScope::getTenantUserRoleId));

        for (TenantUserRole assignment : assignments) {
            if (!assignmentGrantsPermission(contextTenantId, assignment, requiredPermission)) {
                continue;
            }
            List<TenantUserRoleScope> scopes = activeScopesByAssignment.getOrDefault(assignment.getId(), List.of());
            for (TenantUserRoleScope scope : scopes) {
                if (scopeMatchesTarget(contextTenantId, principal.actorId(), scope, target)) {
                    return true;
                }
            }
        }

        recordDenied(auditOnDeny, userOpt.get(), requiredPermission, "SCOPE_OR_PERMISSION_MISMATCH");
        return false;
    }

    private boolean assignmentGrantsPermission(UUID tenantId, TenantUserRole assignment, String requiredPermission) {
        Role role = resolveRole(tenantId, assignment);
        if (role == null || !PrincipalScope.TENANT.name().equals(role.getScope())) {
            return false;
        }
        List<UUID> permIds = rolePermissionRepository.findByRoleId(role.getId()).stream()
                .map(RolePermission::getPermissionId)
                .toList();
        if (permIds.isEmpty()) {
            return false;
        }
        Set<String> grantedCodes = permissionRepository.findAllById(permIds).stream()
                .filter(p -> PrincipalScope.TENANT.name().equals(p.getScope()))
                .map(Permission::getCode)
                .collect(Collectors.toSet());
        return grantedCodes.contains(requiredPermission);
    }

    private Role resolveRole(UUID tenantId, TenantUserRole assignment) {
        if (assignment.getRoleId() != null) {
            return roleRepository.findById(assignment.getRoleId())
                    .filter(r -> r.getTenantId() == null || r.getTenantId().equals(tenantId))
                    .orElse(null);
        }
        return roleRepository.findByTenantIdAndCode(tenantId, assignment.getRoleCode())
                .or(() -> roleRepository.findByScopeAndTenantIdIsNullAndCode(PrincipalScope.TENANT.name(), assignment.getRoleCode()))
                .orElse(null);
    }

    private boolean scopeMatchesTarget(UUID tenantId, UUID actorId, TenantUserRoleScope scope, ResourceTargetDescriptor target) {
        if (!scope.isActive() || scope.getScopeType() == null || !tenantId.equals(scope.getTenantId())) {
            return false;
        }
        ScopeType type = scope.getScopeType();
        return switch (type) {
            case ORGANIZATION -> true;
            case DEPARTMENT -> scope.getDepartmentId() != null && scope.getDepartmentId().equals(target.departmentId());
            case TEAM -> scope.getTeamId() != null && scope.getTeamId().equals(target.teamId());
            case BUSINESS_UNIT -> scope.getBusinessUnitId() != null && scope.getBusinessUnitId().equals(target.businessUnitId());
            case BRANCH -> scope.getBranchId() != null && scope.getBranchId().equals(target.branchId());
            case LOCATION -> scope.getLocationId() != null && scope.getLocationId().equals(target.locationId());
            case ASSIGNED_ONLY -> target.assigneeId() != null && actorId.equals(target.assigneeId());
            case REQUESTER_OWNED -> target.requesterId() != null && actorId.equals(target.requesterId());
            case RESOURCE -> matchesResourceScope(tenantId, scope, target);
        };
    }

    private boolean matchesResourceScope(UUID tenantId, TenantUserRoleScope scope, ResourceTargetDescriptor target) {
        if (scope.getResourceType() == null || scope.getResourceId() == null
                || target.resourceType() == null || target.resourceId() == null) {
            return false;
        }
        String normalizedScopeType = scope.getResourceType().trim().toUpperCase();
        String normalizedTargetType = target.resourceType().trim().toUpperCase();
        if (!normalizedScopeType.equals(normalizedTargetType) || !scope.getResourceId().equals(target.resourceId())) {
            return false;
        }
        ResourceAuthorizationPort port = resourcePorts.get(normalizedScopeType);
        return port != null && port.existsInTenant(tenantId, scope.getResourceId());
    }

    private void recordDenied(boolean auditOnDeny, TenantUser user, String requiredPermission, String reason) {
        if (!auditOnDeny) {
            return;
        }
        auditService.recordTenantEvent(
                user.getTenantId(),
                user.getOrganizationId(),
                user.getId(),
                "TENANT_USER",
                "Authorization",
                requiredPermission,
                "ACCESS_DENIED",
                "AUTHORIZATION_EVALUATOR",
                reason
        );
    }
}
