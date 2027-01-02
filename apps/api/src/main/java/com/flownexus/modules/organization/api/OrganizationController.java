package com.flownexus.modules.organization.api;

import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class OrganizationController {

    private final OrganizationStructureService service;

    public OrganizationController(OrganizationStructureService service) {
        this.service = service;
    }

    // ── Departments ──────────────────────────────────────────────────────────

    @GetMapping("/departments")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<DeptResponse> listDepartments() {
        return service.listDepartments(TenantContext.requireTenantId()).stream().map(DeptResponse::from).toList();
    }

    @GetMapping("/departments/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public DeptResponse getDepartment(@PathVariable UUID id) {
        return DeptResponse.from(service.getDepartment(TenantContext.requireTenantId(), id));
    }

    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DeptResponse createDepartment(@Valid @RequestBody DeptCreateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DeptResponse.from(service.createDepartment(principal.tenantId(), principal.organizationId(), req.name(), req.businessUnitId(), principal));
    }

    @PatchMapping("/departments/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public DeptResponse renameDepartment(@PathVariable UUID id, @RequestBody DeptUpdateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DeptResponse.from(service.updateDepartment(
                principal.tenantId(), id, req.name(), req.businessUnitId(), Boolean.TRUE.equals(req.updateBusinessUnit()), principal));
    }

    @PostMapping("/departments/{id}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DeptResponse archiveDepartment(@PathVariable UUID id, @RequestBody(required = false) ReasonRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DeptResponse.from(service.archiveDepartment(principal.tenantId(), id, req == null ? null : req.reason(), principal));
    }

    // ── Teams ────────────────────────────────────────────────────────────────

    @GetMapping("/departments/{deptId}/teams")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<TeamResponse> listTeams(@PathVariable UUID deptId) {
        return service.listActiveTeamsByDepartment(TenantContext.requireTenantId(), deptId).stream().map(TeamResponse::from).toList();
    }

    @PostMapping("/departments/{deptId}/teams")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public TeamResponse createTeam(@PathVariable UUID deptId, @Valid @RequestBody TeamCreateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return TeamResponse.from(service.createTeam(principal.tenantId(), deptId, req.name(), req.locationId(), principal));
    }

    @PatchMapping("/departments/{deptId}/teams/{teamId}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public TeamResponse renameTeam(@PathVariable UUID deptId, @PathVariable UUID teamId, @RequestBody TeamUpdateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return TeamResponse.from(service.updateTeam(
                principal.tenantId(), deptId, teamId, req.name(), req.locationId(), Boolean.TRUE.equals(req.updateLocation()), principal));
    }

    @PostMapping("/departments/{deptId}/teams/{teamId}/archive")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public TeamResponse archiveTeam(@PathVariable UUID deptId, @PathVariable UUID teamId, @RequestBody(required = false) ReasonRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return TeamResponse.from(service.archiveTeam(principal.tenantId(), deptId, teamId, req == null ? null : req.reason(), principal));
    }

    // ── Organization Settings ────────────────────────────────────────────────

    @GetMapping("/organization/settings")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public SettingsResponse getSettings() {
        var principal = TenantContext.requireTenantPrincipal();
        return SettingsResponse.from(service.getSettings(principal.tenantId(), principal.organizationId()));
    }

    @PatchMapping("/organization/settings")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public SettingsResponse updateSettings(@Valid @RequestBody UpdateSettingsRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return SettingsResponse.from(service.updateSettings(
                principal.tenantId(),
                principal.organizationId(),
                req.invitationExpiryHours(),
                req.designationEnabled(),
                principal
        ));
    }

    // ── Core Organization Configuration Gate ─────────────────────────────────

    @GetMapping("/organization/core-config")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public CoreConfigResponse getCoreConfig() {
        var principal = TenantContext.requireTenantPrincipal();
        return CoreConfigResponse.from(service.getCoreConfiguration(principal.tenantId(), principal.organizationId()));
    }

    @PutMapping("/organization/core-config")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public CoreConfigResponse updateCoreConfig(@RequestBody UpdateCoreConfigRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return CoreConfigResponse.from(service.updateCoreConfiguration(
                principal.tenantId(),
                principal.organizationId(),
                req.orgStructureConfigured(),
                req.employeeDesignationConfigured(),
                req.rolesConfigured(),
                req.permissionsConfigured(),
                req.accessScopesConfigured(),
                principal
        ));
    }

    @PostMapping("/organization/core-config/submit")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public CoreConfigResponse submitCoreConfig() {
        var principal = TenantContext.requireTenantPrincipal();
        return CoreConfigResponse.from(service.submitCoreConfiguration(principal.tenantId(), principal.organizationId(), principal));
    }

    @PostMapping("/organization/core-config/approve")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public CoreConfigResponse approveCoreConfig() {
        var principal = TenantContext.requireTenantPrincipal();
        return CoreConfigResponse.from(service.approveCoreConfiguration(principal.tenantId(), principal.organizationId(), principal));
    }

    @PostMapping("/organization/core-config/reject")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public CoreConfigResponse rejectCoreConfig(@RequestBody(required = false) ReasonRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return CoreConfigResponse.from(service.rejectCoreConfiguration(
                principal.tenantId(),
                principal.organizationId(),
                req == null ? null : req.reason(),
                principal
        ));
    }

    // ── Records ──────────────────────────────────────────────────────────────

    public record NameRequest(@NotBlank String name) {}
    public record DeptCreateRequest(@NotBlank String name, UUID businessUnitId) {}
    public record DeptUpdateRequest(String name, UUID businessUnitId, Boolean updateBusinessUnit) {}
    public record TeamCreateRequest(@NotBlank String name, UUID locationId) {}
    public record TeamUpdateRequest(String name, UUID locationId, Boolean updateLocation) {}
    public record ReasonRequest(String reason) {}
    public record UpdateSettingsRequest(@Min(1) @Max(720) Integer invitationExpiryHours, Boolean designationEnabled) {}

    public record DeptResponse(UUID id, UUID tenantId, UUID businessUnitId, String name, String status, Instant createdAt) {
        static DeptResponse from(Department d) {
            return new DeptResponse(d.getId(), d.getTenantId(), d.getBusinessUnitId(), d.getName(), d.getStatus().name(), d.getCreatedAt());
        }
    }

    public record TeamResponse(UUID id, UUID tenantId, UUID departmentId, UUID locationId, String name, String status) {
        static TeamResponse from(Team t) {
            return new TeamResponse(t.getId(), t.getTenantId(), t.getDepartmentId(), t.getLocationId(), t.getName(), t.getStatus().name());
        }
    }

    public record SettingsResponse(UUID tenantId, int invitationExpiryHours, boolean designationEnabled) {
        static SettingsResponse from(OrganizationSettings s) {
            return new SettingsResponse(s.getTenantId(), s.getInvitationExpiryHours(), s.isDesignationEnabled());
        }
    }

    public record UpdateCoreConfigRequest(
            boolean orgStructureConfigured,
            boolean employeeDesignationConfigured,
            boolean rolesConfigured,
            boolean permissionsConfigured,
            boolean accessScopesConfigured
    ) {}

    public record CoreConfigResponse(
            UUID tenantId,
            String status,
            boolean invitationsAllowed,
            boolean allAreasConfigured,
            boolean designationEnabled,
            long currentVersion,
            Long submittedVersion,
            Long approvedVersion,
            String invalidationReason,
            boolean orgStructureConfigured,
            boolean employeeDesignationConfigured,
            boolean rolesConfigured,
            boolean permissionsConfigured,
            boolean accessScopesConfigured,
            UUID approvedBy,
            Instant approvedAt,
            String rejectionReason,
            Instant updatedAt
    ) {
        static CoreConfigResponse from(OrganizationSettings s) {
            return new CoreConfigResponse(
                    s.getTenantId(),
                    s.getCoreConfigStatus().name(),
                    s.isInvitationsAllowed(),
                    s.allCoreAreasConfigured(),
                    s.isDesignationEnabled(),
                    s.getCoreConfigVersion(),
                    s.getCoreConfigSubmittedVersion(),
                    s.getCoreConfigApprovedVersion(),
                    s.getCoreConfigInvalidationReason(),
                    s.isOrgStructureConfigured(),
                    s.isEmployeeDesignationConfigured(),
                    s.isRolesConfigured(),
                    s.isPermissionsConfigured(),
                    s.isAccessScopesConfigured(),
                    s.getCoreConfigApprovedBy(),
                    s.getCoreConfigApprovedAt(),
                    s.getCoreConfigRejectionReason(),
                    s.getUpdatedAt()
            );
        }
    }
}
