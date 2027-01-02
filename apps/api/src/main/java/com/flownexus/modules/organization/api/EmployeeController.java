package com.flownexus.modules.organization.api;

import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.organization.application.EmployeeLifecycleService;
import com.flownexus.modules.organization.application.InvitationService;
import com.flownexus.modules.organization.domain.Invitation;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class EmployeeController {

    private final EmployeeLifecycleService employeeService;
    private final InvitationService invitationService;

    public EmployeeController(EmployeeLifecycleService employeeService, InvitationService invitationService) {
        this.employeeService = employeeService;
        this.invitationService = invitationService;
    }

    // ── Employees ────────────────────────────────────────────────────────────

    @GetMapping("/employees")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public List<EmployeeResponse> listEmployees() {
        var principal = TenantContext.requireTenantPrincipal();
        return employeeService.listForActor(principal).stream().map(EmployeeResponse::from).toList();
    }

    @GetMapping("/employees/{userId}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public EmployeeResponse getEmployee(@PathVariable UUID userId) {
        var principal = TenantContext.requireTenantPrincipal();
        return EmployeeResponse.from(employeeService.getEmployeeForActor(principal, userId));
    }

    @PostMapping("/employees/{userId}/deactivate")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public EmployeeResponse deactivate(@PathVariable UUID userId, @RequestBody(required = false) ReasonRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return EmployeeResponse.from(employeeService.deactivate(principal.tenantId(), userId, principal, req == null ? null : req.reason()));
    }

    @PostMapping("/employees/{userId}/reactivate-challenge")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public EmployeeLifecycleService.ReactivationChallengeResult createReactivationChallenge(@PathVariable UUID userId) {
        var principal = TenantContext.requireTenantPrincipal();
        return employeeService.createReactivationChallenge(principal.tenantId(), userId, principal);
    }

    @PostMapping("/employees/{userId}/reactivate")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public EmployeeResponse reactivate(@PathVariable UUID userId, @Valid @RequestBody(required = false) ReactivateRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return EmployeeResponse.from(employeeService.reactivate(
                principal.tenantId(),
                userId,
                principal,
                req == null ? null : req.reason(),
                req == null ? null : req.verifiedIdentity(),
                req == null ? null : req.challengeToken(),
                req == null ? null : req.departmentId(),
                req == null ? null : req.teamId(),
                req == null ? null : req.roleCodes(),
                req == null ? null : req.designationId(),
                req != null && Boolean.TRUE.equals(req.clearDesignation())
        ));
    }

    @PostMapping("/employees/{userId}/transfer")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public EmployeeResponse transfer(@PathVariable UUID userId, @Valid @RequestBody TransferRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return EmployeeResponse.from(employeeService.transfer(
                principal.tenantId(),
                userId,
                principal,
                req.departmentId(),
                req.teamId(),
                req.locationId(),
                req.reason()
        ));
    }

    @GetMapping("/employees/{userId}/membership-history")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<MembershipResponse> membershipHistory(@PathVariable UUID userId) {
        var principal = TenantContext.requireTenantPrincipal();
        return employeeService.getMembershipHistoryForActor(principal, userId)
                .stream().map(MembershipResponse::from).toList();
    }

    // ── Invitations ──────────────────────────────────────────────────────────

    @PostMapping("/departments/{deptId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public InvitationService.InvitationResult invite(@PathVariable UUID deptId, @Valid @RequestBody InviteRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return invitationService.invite(
                principal.tenantId(), principal.organizationId(),
                req.email(), req.displayName(), deptId, req.teamId(), req.roleCode(), req.designationId(), principal
        );
    }

    @GetMapping("/departments/{deptId}/invitations")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public List<InvitationResponse> listInvitations(@PathVariable UUID deptId) {
        var principal = TenantContext.requireTenantPrincipal();
        return invitationService.listByDepartment(principal.tenantId(), deptId, principal)
                .stream().map(InvitationResponse::from).toList();
    }

    @PostMapping("/departments/{deptId}/invitations/{invitationId}/resend")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and (hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "') or hasAuthority('" + RoleConstants.TENANT_DEPT_MANAGER + "'))")
    public InvitationService.InvitationResult resendInvitation(@PathVariable UUID deptId, @PathVariable UUID invitationId) {
        var principal = TenantContext.requireTenantPrincipal();
        return invitationService.resendInvitation(principal.tenantId(), deptId, invitationId, principal);
    }

    @PostMapping("/invitations/accept")
    @ResponseStatus(HttpStatus.CREATED)
    public EmployeeResponse acceptInvitation(@Valid @RequestBody AcceptRequest req) {
        return EmployeeResponse.from(invitationService.acceptInvitation(req.token(), req.password()));
    }

    // ── Records ──────────────────────────────────────────────────────────────

    public record ReasonRequest(String reason) {}

    public record ReactivateRequest(
            String reason,
            String verifiedIdentity,
            String challengeToken,
            UUID departmentId,
            UUID teamId,
            List<String> roleCodes,
            UUID designationId,
            Boolean clearDesignation
    ) {}

    public record InviteRequest(
            @NotBlank @Email String email,
            @NotBlank String displayName,
            @NotNull UUID teamId,
            @NotBlank String roleCode,
            UUID designationId
    ) {}

    public record TransferRequest(
            @NotNull UUID departmentId,
            @NotNull UUID teamId,
            UUID locationId,
            String reason
    ) {}

    public record AcceptRequest(@NotBlank String token, @NotBlank String password) {}

    public record EmployeeResponse(
            UUID id,
            UUID tenantId,
            String email,
            String displayName,
            String status,
            UUID departmentId,
            UUID teamId,
            UUID businessUnitId,
            UUID branchId,
            UUID locationId,
            UUID designationId
    ) {
        static EmployeeResponse from(TenantUser u) {
            return new EmployeeResponse(
                    u.getId(), u.getTenantId(), u.getNormalizedEmail(), u.getDisplayName(),
                    u.getStatus().name(), u.getPrimaryDepartmentId(), u.getPrimaryTeamId(),
                    u.getPrimaryBusinessUnitId(), u.getPrimaryBranchId(), u.getPrimaryLocationId(),
                    u.getDesignationId()
            );
        }
    }

    public record InvitationResponse(UUID id, String email, String displayName, UUID departmentId, UUID teamId, String roleCode, UUID designationId, String status, Instant expiresAt) {
        static InvitationResponse from(Invitation inv) {
            return new InvitationResponse(inv.getId(), inv.getNormalizedEmail(), inv.getDisplayName(), inv.getDepartmentId(), inv.getTeamId(), inv.getRoleCode(), inv.getDesignationId(), inv.getStatus().name(), inv.getExpiresAt());
        }
    }

    public record MembershipResponse(
            UUID userId,
            UUID departmentId,
            UUID teamId,
            UUID businessUnitId,
            UUID branchId,
            UUID locationId,
            Instant validFrom,
            Instant validTo,
            UUID changedBy,
            String reason
    ) {
        static MembershipResponse from(MembershipHistory mh) {
            return new MembershipResponse(
                    mh.getUserId(), mh.getDepartmentId(), mh.getTeamId(),
                    mh.getBusinessUnitId(), mh.getBranchId(), mh.getLocationId(),
                    mh.getValidFrom(), mh.getValidTo(), mh.getChangedBy(), mh.getReason()
            );
        }
    }
}
