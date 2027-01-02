package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.domain.BusinessUnit;
import com.flownexus.modules.organization.domain.BusinessUnitStatus;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.organization.domain.DepartmentStatus;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.EmployeeDesignationHistory;
import com.flownexus.modules.organization.domain.Location;
import com.flownexus.modules.organization.domain.LocationStatus;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.domain.TeamStatus;
import com.flownexus.modules.organization.infrastructure.BusinessUnitRepository;
import com.flownexus.modules.organization.infrastructure.DepartmentLocationRepository;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.organization.infrastructure.LocationRepository;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.EmployeeDesignationPort;
import com.flownexus.sharedkernel.security.EmployeeDesignationSnapshot;
import com.flownexus.sharedkernel.security.EmployeeMembershipPort;
import com.flownexus.sharedkernel.security.EmployeeMembershipSnapshot;
import com.flownexus.sharedkernel.security.EmployeeScopeRevocationPort;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

@Service
public class EmployeeLifecycleService {

    private final IdentityUserService identityUserService;
    private final EmployeeDesignationPort employeeDesignationPort;
    private final EmployeeMembershipPort employeeMembershipPort;
    private final EmployeeScopeRevocationPort employeeScopeRevocationPort;
    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final BusinessUnitRepository businessUnitRepository;
    private final LocationRepository locationRepository;
    private final DepartmentLocationRepository departmentLocationRepository;
    private final DesignationRepository designationRepository;
    private final EmployeeDesignationHistoryRepository designationHistoryRepository;
    private final OrganizationSettingsRepository settingsRepository;
    private final MembershipHistoryRepository membershipHistoryRepository;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final AuditService auditService;

    public EmployeeLifecycleService(
            IdentityUserService identityUserService,
            EmployeeDesignationPort employeeDesignationPort,
            EmployeeMembershipPort employeeMembershipPort,
            EmployeeScopeRevocationPort employeeScopeRevocationPort,
            DepartmentRepository departmentRepository,
            TeamRepository teamRepository,
            BusinessUnitRepository businessUnitRepository,
            LocationRepository locationRepository,
            DepartmentLocationRepository departmentLocationRepository,
            DesignationRepository designationRepository,
            EmployeeDesignationHistoryRepository designationHistoryRepository,
            OrganizationSettingsRepository settingsRepository,
            MembershipHistoryRepository membershipHistoryRepository,
            AuthorizationEvaluator authorizationEvaluator,
            AuditService auditService
    ) {
        this.identityUserService = identityUserService;
        this.employeeDesignationPort = employeeDesignationPort;
        this.employeeMembershipPort = employeeMembershipPort;
        this.employeeScopeRevocationPort = employeeScopeRevocationPort;
        this.departmentRepository = departmentRepository;
        this.teamRepository = teamRepository;
        this.businessUnitRepository = businessUnitRepository;
        this.locationRepository = locationRepository;
        this.departmentLocationRepository = departmentLocationRepository;
        this.designationRepository = designationRepository;
        this.designationHistoryRepository = designationHistoryRepository;
        this.settingsRepository = settingsRepository;
        this.membershipHistoryRepository = membershipHistoryRepository;
        this.authorizationEvaluator = authorizationEvaluator;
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
    public ReactivationChallengeResult createReactivationChallenge(UUID tenantId, UUID userId, AuthenticatedPrincipal actor) {
        TenantUser user = requireUser(tenantId, userId);
        if (user.getStatus() == TenantUserStatus.ACTIVE) {
            throw new IllegalStateException("Employee is already active");
        }
        enforceScope(actor, tenantId, user);
        Instant expiresAt = Instant.now().plus(24, java.time.temporal.ChronoUnit.HOURS);
        String rawToken = identityUserService.issueReactivationChallenge(tenantId, userId, expiresAt);
        auditService.recordTenantEvent(tenantId, user.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "TenantUser", userId.toString(), "REACTIVATION_CHALLENGE_ISSUED", "EMPLOYEE_API", null);
        return new ReactivationChallengeResult(userId, rawToken, expiresAt);
    }

    public record ReactivationChallengeResult(UUID userId, String challengeToken, Instant expiresAt) {}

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
        return reactivate(tenantId, userId, actor, reason, verifiedIdentity, null, departmentId, teamId, roleCodes);
    }

    @Transactional
    public TenantUser reactivate(
            UUID tenantId,
            UUID userId,
            AuthenticatedPrincipal actor,
            String reason,
            String verifiedIdentity,
            String challengeToken,
            UUID departmentId,
            UUID teamId,
            List<String> roleCodes
    ) {
        return reactivate(tenantId, userId, actor, reason, verifiedIdentity, challengeToken,
                departmentId, teamId, roleCodes, null, false);
    }

    @Transactional
    public TenantUser reactivate(
            UUID tenantId,
            UUID userId,
            AuthenticatedPrincipal actor,
            String reason,
            String verifiedIdentity,
            String challengeToken,
            UUID departmentId,
            UUID teamId,
            List<String> roleCodes,
            UUID designationId,
            boolean clearDesignation
    ) {
        if (clearDesignation && designationId != null) {
            throw new IllegalArgumentException("Cannot specify both designationId and clearDesignation");
        }

        // Stage 1: Non-locking read of current designation snapshot
        EmployeeDesignationSnapshot initialSnapshot = employeeDesignationPort.readEmployeeDesignationSnapshot(tenantId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));

        TenantUser user = requireUser(tenantId, userId);
        if (user.getStatus() == TenantUserStatus.ACTIVE) {
            throw new IllegalStateException("Employee is already active");
        }
        enforceScope(actor, tenantId, user);

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        if (challengeToken != null && !challengeToken.isBlank()) {
            identityUserService.verifyAndConsumeReactivationChallenge(tenantId, userId, challengeToken);
        } else {
            if (!isOrgAdmin) {
                throw new AccessDeniedException("Cryptographic reactivation challenge token is required");
            }
            if (verifiedIdentity == null || verifiedIdentity.isBlank()) {
                throw new IllegalArgumentException("Identity verification is required before reactivation");
            }
            String trimmedIdentity = verifiedIdentity.trim();
            boolean matchesEmail = user.getNormalizedEmail().equalsIgnoreCase(trimmedIdentity);
            boolean matchesUserCode = user.getUserCode().equals(TenantUser.normalizeUserCode(trimmedIdentity));
            if (!matchesEmail && !matchesUserCode) {
                throw new IllegalArgumentException("Identity verification failed: confirmed email or userCode does not match");
            }
        }

        if (departmentId == null) {
            throw new IllegalArgumentException("Fresh department assignment is required for reactivation");
        }
        departmentRepository.findByIdAndTenantId(departmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found in organization"));

        if (!isOrgAdmin) {
            authorizationEvaluator.requireAccess(
                    actor,
                    "DEPT_EMPLOYEE_MANAGE",
                    ResourceTargetDescriptor.forDepartment(tenantId, departmentId)
            );
        }

        if (teamId != null) {
            Team team = teamRepository.findByIdAndTenantId(teamId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Team not found in organization"));
            if (!team.getDepartmentId().equals(departmentId)) {
                throw new IllegalArgumentException("Team does not belong to the selected department");
            }
        }
        UUID effectiveTeamId = teamId != null ? teamId : user.getPrimaryTeamId();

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

        UUID observedDesigId = initialSnapshot.currentDesignationId();
        UUID targetDesigId = clearDesignation ? null : (designationId != null ? designationId : observedDesigId);

        // Stage 2: Lock OrganizationSettings first when assigning a new non-null designation
        if (designationId != null) {
            OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                    .orElseThrow(() -> new IllegalStateException("Designation management is not enabled for this organization"));
            if (!settings.isDesignationEnabled()) {
                throw new IllegalStateException("Designation management is not enabled for this organization");
            }
        }

        // Stage 3: Sort and lock all non-null Designation rows
        TreeSet<UUID> desigIdsToLock = new TreeSet<>();
        if (observedDesigId != null) {
            desigIdsToLock.add(observedDesigId);
        }
        if (targetDesigId != null) {
            desigIdsToLock.add(targetDesigId);
        }

        Designation targetDesignation = null;
        for (UUID dId : desigIdsToLock) {
            Optional<Designation> lockedDesig = designationRepository.findByTenantIdAndIdForUpdate(tenantId, dId);
            if (dId.equals(targetDesigId)) {
                targetDesignation = lockedDesig.orElseThrow(() -> new ResourceNotFoundException("Designation not found in organization"));
            }
        }
        if (targetDesignation != null && !targetDesignation.isActive()) {
            throw new IllegalStateException("Archived designation cannot remain assigned on reactivation; clear or replace designation");
        }

        // Stage 4 & 5: Lock TenantUser last and revalidate snapshot
        EmployeeDesignationSnapshot lockedSnapshot = employeeDesignationPort.lockEmployeeForDesignationUpdate(tenantId, userId);
        if (!Objects.equals(observedDesigId, lockedSnapshot.currentDesignationId())) {
            throw new IllegalStateException("Employee designation changed concurrently; please retry reactivation");
        }
        if (lockedSnapshot.active()) {
            throw new IllegalStateException("Employee is already active");
        }

        Instant now = Instant.now();
        user = requireUser(tenantId, userId);
        user.reactivate(now);
        user.setPrimaryMembership(departmentId, effectiveTeamId, now);

        if (!Objects.equals(observedDesigId, targetDesigId)) {
            Optional<EmployeeDesignationHistory> openOpt = designationHistoryRepository.findByTenantIdAndUserIdAndValidToIsNull(tenantId, userId);
            Instant effectiveNow = EmployeeDesignationHistory.computeEffectiveNow(
                    now,
                    openOpt.map(EmployeeDesignationHistory::getValidFrom).orElse(null)
            );
            if (openOpt.isPresent()) {
                EmployeeDesignationHistory open = openOpt.get();
                open.close(effectiveNow);
                // Flush closing UPDATE before inserting the next open row to satisfy uq_emp_desig_history_current on PostgreSQL.
                designationHistoryRepository.saveAndFlush(open);
            }
            EmployeeDesignationHistory next = designationHistoryRepository.save(new EmployeeDesignationHistory(
                    UUID.randomUUID(), tenantId, userId, targetDesigId, effectiveNow, actor.actorId(),
                    reason != null ? reason : "Reactivation designation review"
            ));
            user.updateDesignationId(targetDesigId, effectiveNow);
            String desigAction = targetDesigId == null
                    ? "EMPLOYEE_DESIGNATION_CLEARED"
                    : (observedDesigId == null ? "EMPLOYEE_DESIGNATION_ASSIGNED" : "EMPLOYEE_DESIGNATION_CHANGED");
            auditService.recordTenantEvent(tenantId, user.getOrganizationId(), actor.actorId(), primaryRole(actor),
                    "TenantUser", userId.toString(), desigAction, "EMPLOYEE_API",
                    "historyId=" + next.getId() + ",prev=" + observedDesigId + ",next=" + targetDesigId);
        }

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
    public List<TenantUser> listForActor(AuthenticatedPrincipal actor) {
        UUID tenantId = actor.tenantId();
        if (authorizationEvaluator.hasAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId))) {
            return identityUserService.listByTenantId(tenantId);
        }
        List<UUID> deptIds = identityUserService.findAuthorizedDepartmentIds(tenantId, actor.actorId());
        if (deptIds.isEmpty()) {
            throw new AccessDeniedException("No authorized department scope for employee listing");
        }
        return identityUserService.listByTenantIdAndDepartmentIds(tenantId, deptIds);
    }

    @Transactional(readOnly = true)
    public TenantUser getEmployeeForActor(AuthenticatedPrincipal actor, UUID userId) {
        TenantUser target = requireUser(actor.tenantId(), userId);
        if (actor.actorId().equals(target.getId())) {
            return target;
        }
        enforceScope(actor, actor.tenantId(), target);
        return target;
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

    @Transactional(readOnly = true)
    public List<MembershipHistory> getMembershipHistoryForActor(AuthenticatedPrincipal actor, UUID userId) {
        TenantUser target = requireUser(actor.tenantId(), userId);
        if (!actor.actorId().equals(userId)) {
            enforceScope(actor, actor.tenantId(), target);
        }
        return membershipHistoryRepository.findByTenantIdAndUserIdOrderByValidFromDesc(actor.tenantId(), userId);
    }

    /**
     * Atomic 10-step employee transfer (LLD-03 / OS-DEC-06):
     * - Acquires locks in global order.
     * - Closes previous MembershipHistory and opens a new row.
     * - Updates TenantUser primary membership.
     * - Automatically revokes old non-ORGANIZATION scoped role grants (OS-DEC-06).
     */
    @Transactional
    public TenantUser transfer(
            UUID tenantId,
            UUID userId,
            AuthenticatedPrincipal actor,
            UUID targetDepartmentId,
            UUID targetTeamId,
            UUID requestedLocationId,
            String reason
    ) {
        authorizationEvaluator.requireAccess(actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(tenantId));
        if (targetDepartmentId == null || targetTeamId == null) {
            throw new IllegalArgumentException("departmentId and teamId are required for employee transfer");
        }

        // Step 1: Non-locking pre-read
        EmployeeMembershipSnapshot preRead = employeeMembershipPort.readSnapshot(tenantId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));
        if (!preRead.active()) {
            throw new IllegalStateException("Deactivated employees cannot be transferred; use reactivation instead.");
        }

        // Step 2: Global lock order: OrganizationSettings -> BusinessUnit -> Location -> Departments (UUID asc) -> Teams (UUID asc) -> TenantUser
        settingsRepository.findByTenantIdForUpdate(tenantId);

        Department destDeptPreview = departmentRepository.findByIdAndTenantId(targetDepartmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Destination department not found"));
        if (destDeptPreview.getBusinessUnitId() != null) {
            BusinessUnit bu = businessUnitRepository.findByIdAndTenantIdForUpdate(destDeptPreview.getBusinessUnitId(), tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Destination Business Unit not found"));
            if (bu.getStatus() != BusinessUnitStatus.ACTIVE) {
                throw new IllegalStateException("Cannot transfer employee to an archived Business Unit.");
            }
        }

        Location effectiveLocation = null;
        if (requestedLocationId != null) {
            effectiveLocation = locationRepository.findByIdAndTenantIdForUpdate(requestedLocationId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Destination location not found"));
            if (effectiveLocation.getStatus() != LocationStatus.ACTIVE) {
                throw new IllegalStateException("Cannot transfer employee to an archived location.");
            }
        }

        // Lock source/dest departments in ascending UUID order
        Department destDept = null;
        TreeSet<UUID> deptIdsToLock = new TreeSet<>();
        if (preRead.primaryDepartmentId() != null) {
            deptIdsToLock.add(preRead.primaryDepartmentId());
        }
        deptIdsToLock.add(targetDepartmentId);
        for (UUID dId : deptIdsToLock) {
            Department locked = departmentRepository.findByIdAndTenantIdForUpdate(dId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Department not found: " + dId));
            if (dId.equals(targetDepartmentId)) {
                destDept = locked;
            }
        }

        // Lock source/dest teams in ascending UUID order
        Team destTeam = null;
        TreeSet<UUID> teamIdsToLock = new TreeSet<>();
        if (preRead.primaryTeamId() != null) {
            teamIdsToLock.add(preRead.primaryTeamId());
        }
        teamIdsToLock.add(targetTeamId);
        for (UUID tId : teamIdsToLock) {
            Team locked = teamRepository.findByIdAndTenantIdForUpdate(tId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Team not found: " + tId));
            if (tId.equals(targetTeamId)) {
                destTeam = locked;
            }
        }

        // Lock TenantUser last
        EmployeeMembershipSnapshot lockedUser = employeeMembershipPort.lockEmployeeForTransfer(tenantId, userId);

        // Step 3: Post-lock revalidation
        if (!lockedUser.active()) {
            throw new IllegalStateException("Employee is no longer active.");
        }
        if (!Objects.equals(preRead.primaryDepartmentId(), lockedUser.primaryDepartmentId())
                || !Objects.equals(preRead.primaryTeamId(), lockedUser.primaryTeamId())
                || !Objects.equals(preRead.primaryLocationId(), lockedUser.primaryLocationId())) {
            throw new IllegalStateException("Employee membership changed concurrently; please retry transfer.");
        }
        if (destDept == null || destDept.getStatus() != DepartmentStatus.ACTIVE) {
            throw new IllegalStateException("Destination department is archived.");
        }
        if (destTeam == null || destTeam.getStatus() != TeamStatus.ACTIVE || !destTeam.getDepartmentId().equals(targetDepartmentId)) {
            throw new IllegalStateException("Destination team must be active and belong to the destination department.");
        }
        UUID effectiveLocationId = requestedLocationId != null ? requestedLocationId : destTeam.getLocationId();
        if (effectiveLocationId != null && effectiveLocation == null) {
            effectiveLocation = locationRepository.findByIdAndTenantIdForUpdate(effectiveLocationId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Team location not found"));
            if (effectiveLocation.getStatus() != LocationStatus.ACTIVE) {
                throw new IllegalStateException("Destination location is archived.");
            }
        }
        if (effectiveLocationId != null) {
            var deptMappings = departmentLocationRepository.findByTenantIdAndDepartmentId(tenantId, targetDepartmentId);
            if (!deptMappings.isEmpty() && deptMappings.stream().noneMatch(m -> m.getLocationId().equals(effectiveLocationId))) {
                throw new IllegalStateException("Selected location is not mapped to the destination department.");
            }
        }
        if (Objects.equals(lockedUser.primaryDepartmentId(), targetDepartmentId)
                && Objects.equals(lockedUser.primaryTeamId(), targetTeamId)
                && Objects.equals(lockedUser.primaryLocationId(), effectiveLocationId)) {
            throw new IllegalStateException("Employee is already assigned to the specified department, team, and location.");
        }

        UUID effectiveBusinessUnitId = destDept.getBusinessUnitId();
        UUID effectiveBranchId = effectiveLocation != null ? effectiveLocation.getBranchId() : null;

        // Step 4-6: Monotonic effectiveNow, close previous open MembershipHistory, flush, insert new row
        Optional<MembershipHistory> openOpt = membershipHistoryRepository.findCurrentByTenantIdAndUserId(tenantId, userId);
        Instant effectiveNow = MembershipHistory.computeEffectiveNow(
                Instant.now(),
                openOpt.map(MembershipHistory::getValidFrom).orElse(null)
        );
        if (openOpt.isPresent()) {
            MembershipHistory open = openOpt.get();
            open.close(effectiveNow);
            membershipHistoryRepository.saveAndFlush(open);
        }
        membershipHistoryRepository.save(new MembershipHistory(
                UUID.randomUUID(),
                tenantId,
                userId,
                targetDepartmentId,
                targetTeamId,
                effectiveBusinessUnitId,
                effectiveBranchId,
                effectiveLocationId,
                effectiveNow,
                actor.actorId(),
                reason != null && !reason.isBlank() ? reason.trim() : "Employee organizational transfer"
        ));

        // Step 7: Update TenantUser primary membership
        employeeMembershipPort.applyPrimaryMembership(
                tenantId, userId, targetDepartmentId, targetTeamId,
                effectiveBusinessUnitId, effectiveBranchId, effectiveLocationId, effectiveNow
        );

        // Step 8: Revoke old non-ORGANIZATION scoped grants (OS-DEC-06)
        int revokedScopes = employeeScopeRevocationPort.revokeNonOrgScopesForUser(tenantId, userId);

        TenantUser updated = requireUser(tenantId, userId);

        // Step 9: Audit events
        auditService.recordTenantEvent(tenantId, updated.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "TenantUser", userId.toString(), "EMPLOYEE_TRANSFERRED", "EMPLOYEE_API",
                "fromDept=" + lockedUser.primaryDepartmentId() + ",toDept=" + targetDepartmentId + ",toTeam=" + targetTeamId);
        if (revokedScopes > 0) {
            auditService.recordTenantEvent(tenantId, updated.getOrganizationId(), actor.actorId(), primaryRole(actor),
                    "TenantUser", userId.toString(), "ROLE_SCOPES_REVOKED_ON_TRANSFER", "EMPLOYEE_API",
                    "revokedCount=" + revokedScopes);
        }
        return updated;
    }

    private TenantUser requireUser(UUID tenantId, UUID userId) {
        return identityUserService.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee not found"));
    }

    private void enforceScope(AuthenticatedPrincipal actor, UUID tenantId, TenantUser target) {
        ResourceTargetDescriptor descriptor = target.getPrimaryDepartmentId() != null
                ? ResourceTargetDescriptor.forDepartment(tenantId, target.getPrimaryDepartmentId())
                : ResourceTargetDescriptor.forOrganization(tenantId);
        boolean authorized = authorizationEvaluator.hasAccess(actor, "ORG_EMPLOYEE_MANAGE", descriptor)
                || (target.getPrimaryDepartmentId() != null
                        && authorizationEvaluator.hasAccess(actor, "DEPT_EMPLOYEE_MANAGE", descriptor));
        if (!authorized) {
            throw new AccessDeniedException("Insufficient authority to manage employee in this department");
        }
    }

    private String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().isEmpty() ? "UNKNOWN" : actor.roles().iterator().next();
    }
}
