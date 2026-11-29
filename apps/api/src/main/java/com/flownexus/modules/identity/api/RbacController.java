package com.flownexus.modules.identity.api;

import com.flownexus.modules.identity.application.RbacService;
import com.flownexus.modules.identity.domain.Permission;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/rbac")
@PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('RBAC_ROLE_MANAGE'))")
public class RbacController {

    private final RbacService rbacService;

    public RbacController(RbacService rbacService) {
        this.rbacService = rbacService;
    }

    @GetMapping("/permissions")
    public List<PermissionResponse> listPermissions() {
        return rbacService.listTenantPermissions().stream().map(PermissionResponse::from).toList();
    }

    @GetMapping("/roles")
    public List<RoleResponse> listRoles() {
        return rbacService.listAvailableRolesForTenant(TenantContext.requireTenantId())
                .stream().map(RoleResponse::from).toList();
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public RoleResponse createCustomRole(@Valid @RequestBody CreateRoleRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return RoleResponse.from(rbacService.createCustomRole(
                principal.tenantId(),
                principal.organizationId(),
                req.code(),
                req.name(),
                req.description(),
                req.permissionCodes(),
                principal
        ));
    }

    @PostMapping("/users/{userId}/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public UserRoleResponse assignRole(@PathVariable UUID userId, @Valid @RequestBody AssignRoleRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return UserRoleResponse.from(rbacService.assignRoleToUser(
                principal.tenantId(),
                principal.organizationId(),
                userId,
                req.roleCode(),
                req.departmentId(),
                principal
        ));
    }

    public record CreateRoleRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            List<String> permissionCodes
    ) {}

    public record AssignRoleRequest(@NotBlank String roleCode, UUID departmentId) {}

    public record PermissionResponse(UUID id, String code, String scope, String description) {
        static PermissionResponse from(Permission p) {
            return new PermissionResponse(p.getId(), p.getCode(), p.getScope(), p.getDescription());
        }
    }

    public record RoleResponse(UUID id, UUID tenantId, String scope, String code, String name, String description, boolean isSystem) {
        static RoleResponse from(Role r) {
            return new RoleResponse(r.getId(), r.getTenantId(), r.getScope(), r.getCode(), r.getName(), r.getDescription(), r.isSystem());
        }
    }

    public record UserRoleResponse(UUID id, UUID userId, String roleCode, UUID roleId, UUID departmentId, Instant grantedAt) {
        static UserRoleResponse from(TenantUserRole r) {
            return new UserRoleResponse(r.getId(), r.getUserId(), r.getRoleCode(), r.getRoleId(), r.getDepartmentId(), r.getGrantedAt());
        }
    }
}
