package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class EmployeeLifecycleService {

    private final IdentityUserService identityUserService;
    private final MembershipHistoryRepository membershipHistoryRepository;
    private final AuditService auditService;

    public EmployeeLifecycleService(
            IdentityUserService identityUserService,
            MembershipHistoryRepository membershipHistoryRepository,
            AuditService auditService
    ) {
        this.identityUserService = identityUserService;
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
    public TenantUser reactivate(UUID tenantId, UUID userId, AuthenticatedPrincipal actor, String reason) {
        TenantUser user = requireUser(tenantId, userId);
        if (user.getStatus() == TenantUserStatus.ACTIVE) {
            throw new IllegalStateException("Employee is already active");
        }
        enforceScope(actor, tenantId, user);
        Instant now = Instant.now();
        user.reactivate(now);
        TenantUser saved = identityUserService.save(user);

        auditService.recordTenantEvent(tenantId, user.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "TenantUser", userId.toString(), "EMPLOYEE_REACTIVATED", "EMPLOYEE_API", reason);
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
