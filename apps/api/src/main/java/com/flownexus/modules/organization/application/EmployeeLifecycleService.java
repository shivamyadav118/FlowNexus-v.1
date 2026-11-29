package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class EmployeeLifecycleService {

    private final IdentityUserService identityUserService;
    private final DepartmentRepository departmentRepository;
    private final MembershipHistoryRepository membershipHistoryRepository;
    private final AuditService auditService;

    public EmployeeLifecycleService(
            IdentityUserService identityUserService,
            DepartmentRepository departmentRepository,
            MembershipHistoryRepository membershipHistoryRepository,
            AuditService auditService
    ) {
        this.identityUserService = identityUserService;
        this.departmentRepository = departmentRepository;
        this.membershipHistoryRepository = membershipHistoryRepository;
        this.auditService = auditService;
    }

    @Transactional
    public TenantUser deactivate(UUID tenantId, UUID userId, AuthenticatedPrincipal actor, String reason) {
        TenantUser user = requireUser(tenantId, userId);
        if (user.getStatus() == TenantUserStatus.DEACTIVATED) {
            throw new IllegalStateException("Employee is already deactivated");
        }
        enforceScope(actor, tenantId, user);
        Instant now = Instant.now();
        user.deactivate(now);
        TenantUser saved = identityUserService.save(user);
        identityUserService.revokeAllRefreshTokensForUser(userId, "USER_DEACTIVATED");
        identityUserService.clearUserRoles(tenantId, userId);

        membershipHistoryRepository.findCurrentByTenantIdAndUserId(tenantId, userId)
                .ifPresent(mh -> {
                    mh.close(now);
                    membershipHistoryRepository.save(mh);
                });

        auditService.recordTenantEvent(tenantId, user.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "TenantUser", userId.toString(), "EMPLOYEE_DEACTIVATED", "EMPLOYEE_API", reason);
        return saved;
    }

    @Transactional
    public TenantUser reactivate(
            UUID tenantId,
            UUID userId,
            AuthenticatedPrincipal actor,
            String reason,
            String verifiedIdentity,
            UUID departmentId,
            UUID teamId,
            List<String> roleCodes
    ) {
        TenantUser user = requireUser(tenantId, userId);
        if (user.getStatus() == TenantUserStatus.ACTIVE) {
            throw new IllegalStateException("Employee is already active");
        }
        enforceScope(actor, tenantId, user);

        if (verifiedIdentity == null || verifiedIdentity.isBlank()) {
            throw new IllegalArgumentException("Identity verification is required before reactivation");
        }
        String trimmedIdentity = verifiedIdentity.trim();
        boolean matchesEmail = user.getNormalizedEmail().equalsIgnoreCase(trimmedIdentity);
        boolean matchesUserCode = user.getUserCode().equalsIgnoreCase(trimmedIdentity);
        if (!matchesEmail && !matchesUserCode) {
            throw new IllegalArgumentException("Identity verification failed: confirmed email or userCode does not match");
        }

        if (departmentId == null) {
            throw new IllegalArgumentException("Fresh department assignment is required for reactivation");
        }
        departmentRepository.findByIdAndTenantId(departmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found in organization"));

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        if (!isOrgAdmin) {
            UUID managerDeptId = identityUserService.findByIdAndTenantId(actor.actorId(), tenantId)
                    .map(TenantUser::getPrimaryDepartmentId)
                    .orElse(null);
            if (managerDeptId == null || !managerDeptId.equals(departmentId)) {
                throw new AccessDeniedException("Department Manager may only reactivate into their own department");
            }
        }

        if (roleCodes == null || roleCodes.isEmpty()) {
            throw new IllegalArgumentException("Fresh role assignment is required for reactivation");
        }

        List<String> validatedRoles = new ArrayList<>();
        for (String rawRole : roleCodes) {
            String normalizedRole = rawRole == null ? "" : rawRole.trim().toUpperCase(Locale.ROOT);
            var validRole = identityUserService.findTenantRoleByCode(tenantId, normalizedRole)
                    .orElseThrow(() -> new AccessDeniedException("Invalid or unauthorized role: " + normalizedRole));
            if (!isOrgAdmin && identityUserService.isPrivilegedTenantRole(tenantId, validRole.getCode())) {
                throw new AccessDeniedException("Insufficient authority to grant privileged role: " + validRole.getCode());
            }
            validatedRoles.add(validRole.getCode());
        }

        Instant now = Instant.now();
        UUID effectiveTeamId = teamId != null ? teamId : user.getPrimaryTeamId();
        user.reactivate(now);
        user.setPrimaryMembership(departmentId, effectiveTeamId, now);
        TenantUser saved = identityUserService.save(user);

        membershipHistoryRepository.save(new MembershipHistory(
                UUID.randomUUID(), tenantId, userId,
                departmentId, effectiveTeamId, now, actor.actorId(),
                reason != null ? reason : "Reactivation membership review"
        ));

        identityUserService.replaceUserRoles(tenantId, userId, validatedRoles, departmentId, actor.actorId());

        String auditMetadata = "dept=" + departmentId + ",roles=" + String.join(",", validatedRoles)
                + (reason != null && !reason.isBlank() ? ",reason=" + reason : "");
        auditService.recordTenantEvent(tenantId, user.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "TenantUser", userId.toString(), "EMPLOYEE_REACTIVATED", "EMPLOYEE_API", auditMetadata);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<TenantUser> listByTenant(UUID tenantId) {
        return identityUserService.listByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public TenantUser getEmployee(UUID tenantId, UUID userId) {
        return requireUser(tenantId, userId);
    }

    @Transactional(readOnly = true)
    public List<MembershipHistory> getMembershipHistory(UUID tenantId, UUID userId) {
        requireUser(tenantId, userId);
        return membershipHistoryRepository.findByTenantIdAndUserIdOrderByValidFromDesc(tenantId, userId);
    }

    private TenantUser requireUser(UUID tenantId, UUID userId) {
        return identityUserService.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));
    }

    private void enforceScope(AuthenticatedPrincipal actor, UUID tenantId, TenantUser target) {
        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        boolean isDeptManager = actor.roles().contains(RoleConstants.TENANT_DEPT_MANAGER);
        if (isOrgAdmin) return;
        if (isDeptManager) {
            UUID managerDeptId = identityUserService.findByIdAndTenantId(actor.actorId(), tenantId)
                    .map(TenantUser::getPrimaryDepartmentId)
                    .orElse(null);
            if (managerDeptId == null || !managerDeptId.equals(target.getPrimaryDepartmentId())) {
                throw new AccessDeniedException("Department Manager may only manage employees in their own department");
            }
            return;
        }
        throw new AccessDeniedException("Insufficient authority to manage employees");
    }

    private String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().isEmpty() ? "UNKNOWN" : actor.roles().iterator().next();
    }
}
