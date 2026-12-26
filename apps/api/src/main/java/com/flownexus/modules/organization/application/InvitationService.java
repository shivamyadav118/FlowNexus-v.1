package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.domain.Designation;
import com.flownexus.modules.organization.domain.EmployeeDesignationHistory;
import com.flownexus.modules.organization.domain.Invitation;
import com.flownexus.modules.organization.domain.InvitationStatus;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.domain.Team;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.DesignationRepository;
import com.flownexus.modules.organization.infrastructure.EmployeeDesignationHistoryRepository;
import com.flownexus.modules.organization.infrastructure.InvitationRepository;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.modules.organization.infrastructure.TeamRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.OrganizationStatusPort;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
public class InvitationService {

    private static final Logger log = LoggerFactory.getLogger(InvitationService.class);
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 3;

    private final InvitationRepository invitationRepository;
    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final DesignationRepository designationRepository;
    private final EmployeeDesignationHistoryRepository designationHistoryRepository;
    private final IdentityUserService identityUserService;
    private final MembershipHistoryRepository membershipHistoryRepository;
    private final OrganizationSettingsRepository settingsRepository;
    private final OrganizationStatusPort organizationStatusPort;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final InvitationEmailSender invitationEmailSender;
    private final SecureRandom secureRandom = new SecureRandom();

    public InvitationService(
            InvitationRepository invitationRepository,
            DepartmentRepository departmentRepository,
            TeamRepository teamRepository,
            DesignationRepository designationRepository,
            EmployeeDesignationHistoryRepository designationHistoryRepository,
            IdentityUserService identityUserService,
            MembershipHistoryRepository membershipHistoryRepository,
            OrganizationSettingsRepository settingsRepository,
            OrganizationStatusPort organizationStatusPort,
            AuthorizationEvaluator authorizationEvaluator,
            PasswordEncoder passwordEncoder,
            AuditService auditService) {
        this(invitationRepository, departmentRepository, teamRepository, designationRepository,
                designationHistoryRepository, identityUserService, membershipHistoryRepository,
                settingsRepository, organizationStatusPort, authorizationEvaluator, passwordEncoder,
                auditService, null);
    }

    @Autowired
    public InvitationService(
            InvitationRepository invitationRepository,
            DepartmentRepository departmentRepository,
            TeamRepository teamRepository,
            DesignationRepository designationRepository,
            EmployeeDesignationHistoryRepository designationHistoryRepository,
            IdentityUserService identityUserService,
            MembershipHistoryRepository membershipHistoryRepository,
            OrganizationSettingsRepository settingsRepository,
            OrganizationStatusPort organizationStatusPort,
            AuthorizationEvaluator authorizationEvaluator,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            @Autowired(required = false) InvitationEmailSender invitationEmailSender) {
        this.invitationRepository = invitationRepository;
        this.departmentRepository = departmentRepository;
        this.teamRepository = teamRepository;
        this.designationRepository = designationRepository;
        this.designationHistoryRepository = designationHistoryRepository;
        this.identityUserService = identityUserService;
        this.membershipHistoryRepository = membershipHistoryRepository;
        this.settingsRepository = settingsRepository;
        this.organizationStatusPort = organizationStatusPort;
        this.authorizationEvaluator = authorizationEvaluator;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.invitationEmailSender = invitationEmailSender;
    }

    @Transactional
    public InvitationResult invite(
            UUID tenantId, UUID organizationId, String email,
            String displayName, UUID departmentId, UUID teamId, String roleCode,
            AuthenticatedPrincipal actor) {
        return invite(tenantId, organizationId, email, displayName, departmentId, teamId, roleCode, null, actor);
    }

    @Transactional
    public InvitationResult invite(
            UUID tenantId, UUID organizationId, String email,
            String displayName, UUID departmentId, UUID teamId, String roleCode,
            UUID designationId, AuthenticatedPrincipal actor) {
        departmentRepository.findByIdAndTenantId(departmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found in organization"));

        ResourceTargetDescriptor deptTarget = ResourceTargetDescriptor.forDepartment(tenantId, departmentId);
        boolean isOrgAdmin = authorizationEvaluator.hasAccess(actor, "ORG_EMPLOYEE_MANAGE", deptTarget);
        boolean isDeptManager = authorizationEvaluator.hasAccess(actor, "DEPT_EMPLOYEE_MANAGE", deptTarget);
        if (!isOrgAdmin && !isDeptManager) {
            throw new AccessDeniedException("Insufficient authority to invite employees into this department");
        }

        if (teamId != null) {
            Team team = teamRepository.findByIdAndTenantId(teamId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Team not found in organization"));
            if (!team.getDepartmentId().equals(departmentId)) {
                throw new IllegalArgumentException("Team does not belong to the selected department");
            }
        }

        String normalizedRole = roleCode == null ? "" : roleCode.trim().toUpperCase(Locale.ROOT);
        var validRole = identityUserService.findTenantRoleByCode(tenantId, normalizedRole)
                .orElseThrow(() -> new AccessDeniedException("Invalid or unauthorized role: " + normalizedRole));

        if (!isOrgAdmin && identityUserService.isPrivilegedTenantRole(tenantId, validRole.getCode())) {
            throw new AccessDeniedException("Insufficient authority to grant privileged role: " + validRole.getCode());
        }

        // Global lock order: OrganizationSettings -> Designation -> Invitation
        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId).orElse(null);
        if (settings == null || !settings.isInvitationsAllowed()) {
            throw new IllegalStateException(
                    "Employee invitations are disabled until Core Organization Configuration is approved");
        }
        if (designationId != null) {
            if (!settings.isDesignationEnabled()) {
                throw new IllegalStateException("Designation management is not enabled for this organization");
            }
            Designation designation = designationRepository.findByTenantIdAndIdForUpdate(tenantId, designationId)
                    .orElseThrow(() -> new ResourceNotFoundException("Designation not found in organization"));
            if (!designation.isActive()) {
                throw new IllegalStateException("Archived designation cannot be assigned to an invitation");
            }
        }

        String normalized = email.trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();

        invitationRepository.findByTenantIdAndNormalizedEmailAndStatus(tenantId, normalized, InvitationStatus.PENDING)
                .ifPresent(existing -> {
                    existing.cancel(now);
                    invitationRepository.save(existing);
                });

        int expiryHours = settings.getInvitationExpiryHours();

        String rawToken = generateToken();
        String tokenHash = sha256(rawToken);

        Invitation invitation = invitationRepository.save(new Invitation(
                UUID.randomUUID(), tenantId, organizationId, normalized,
                displayName.trim(), departmentId, teamId, validRole.getCode(),
                designationId, tokenHash, now.plus(expiryHours, ChronoUnit.HOURS), actor.actorId(), now));

        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "Invitation", invitation.getId().toString(), "INVITATION_SENT", "INVITATION_API", normalized);

        boolean emailDispatched = dispatchInvitationEmail(
                tenantId, normalized, displayName.trim(), validRole.getCode(), rawToken, invitation.getExpiresAt());

        return new InvitationResult(invitation.getId(), rawToken, invitation.getExpiresAt(), emailDispatched);
    }

    @Transactional
    public TenantUser acceptInvitation(String rawToken, String password) {
        // Two-stage deadlock-free global lock order: OrganizationSettings ->
        // Designation -> Invitation -> TenantUser
        String tokenHash = sha256(rawToken);
        Invitation initial = invitationRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found or already used"));

        UUID tenantId = initial.getTenantId();
        UUID organizationId = initial.getOrganizationId();
        UUID observedDesignationId = initial.getDesignationId();

        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId)
                .orElseThrow(() -> new IllegalStateException("Organization settings not found"));
        if (observedDesignationId != null) {
            if (!settings.isDesignationEnabled()) {
                throw new IllegalStateException("Designation management is not enabled for this organization");
            }
            Designation designation = designationRepository
                    .findByTenantIdAndIdForUpdate(tenantId, observedDesignationId)
                    .orElseThrow(
                            () -> new ResourceNotFoundException("Invitation designation not found in organization"));
            if (!designation.isActive()) {
                throw new IllegalStateException("Invitation references an archived designation");
            }
        }

        Invitation invitation = invitationRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found or already used"));

        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        if (!invitation.isPendingAndValid(now)) {
            throw new IllegalStateException("Invitation has expired or is no longer valid");
        }
        if (!Objects.equals(observedDesignationId, invitation.getDesignationId())) {
            throw new IllegalStateException("Invitation designation changed concurrently; please retry");
        }

        if (!organizationStatusPort.isOrganizationActive(tenantId)) {
            throw new IllegalStateException("Organization is not active");
        }
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must not exceed 72 UTF-8 bytes");
        }

        if (identityUserService.findByTenantIdAndEmail(tenantId, invitation.getNormalizedEmail()).isPresent()) {
            throw new IllegalStateException("Account already exists for this email in the organization");
        }

        identityUserService.findTenantRoleByCode(tenantId, invitation.getRoleCode())
                .orElseThrow(
                        () -> new AccessDeniedException("Invitation role is no longer valid in this organization"));

        UUID userId = UUID.randomUUID();
        TenantUser invitedUser = new TenantUser(
                userId, tenantId, organizationId,
                invitation.getNormalizedEmail(),
                passwordEncoder.encode(password),
                invitation.getDisplayName(),
                TenantUserStatus.ACTIVE,
                now);
        invitedUser.markEmailVerified(now);
        invitedUser.setPrimaryMembership(invitation.getDepartmentId(), invitation.getTeamId(), now);
        if (observedDesignationId != null) {
            invitedUser.updateDesignationId(observedDesignationId, now);
        }
        TenantUser user = persistUserWithCodeRetry(invitedUser);

        identityUserService.assignRole(tenantId, userId, invitation.getRoleCode(), invitation.getDepartmentId(),
                invitation.getInvitedBy());

        membershipHistoryRepository.save(new MembershipHistory(
                UUID.randomUUID(), tenantId, userId,
                invitation.getDepartmentId(), invitation.getTeamId(),
                now, invitation.getInvitedBy(), "Initial membership via invitation"));

        if (observedDesignationId != null) {
            EmployeeDesignationHistory desigHistory = designationHistoryRepository.save(new EmployeeDesignationHistory(
                    UUID.randomUUID(), tenantId, userId,
                    observedDesignationId, now, userId,
                    "Initial designation via invitation acceptance"));
            auditService.recordTenantEvent(tenantId, organizationId, userId, invitation.getRoleCode(),
                    "TenantUser", userId.toString(), "EMPLOYEE_DESIGNATION_ASSIGNED", "INVITATION_API",
                    "historyId=" + desigHistory.getId() + ",desig=" + observedDesignationId + ",invitedBy="
                            + invitation.getInvitedBy());
        }

        invitation.accept(now);
        invitationRepository.save(invitation);

        auditService.recordTenantEvent(tenantId, organizationId, userId, invitation.getRoleCode(),
                "TenantUser", userId.toString(), "INVITATION_ACCEPTED", "INVITATION_API", null);

        return user;
    }

    @Transactional
    public InvitationResult resendInvitation(UUID tenantId, UUID departmentId, UUID invitationId,
            AuthenticatedPrincipal actor) {
        Invitation initial = invitationRepository.findById(invitationId)
                .filter(inv -> inv.getTenantId().equals(tenantId) && inv.getDepartmentId().equals(departmentId))
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found in department"));

        ResourceTargetDescriptor deptTarget = ResourceTargetDescriptor.forDepartment(tenantId, departmentId);
        if (!authorizationEvaluator.hasAccess(actor, "ORG_EMPLOYEE_MANAGE", deptTarget)
                && !authorizationEvaluator.hasAccess(actor, "DEPT_EMPLOYEE_MANAGE", deptTarget)) {
            throw new AccessDeniedException("Insufficient authority to resend invitation for this department");
        }

        OrganizationSettings settings = settingsRepository.findByTenantIdForUpdate(tenantId).orElse(null);
        if (settings == null || !settings.isInvitationsAllowed()) {
            throw new IllegalStateException(
                    "Employee invitations are disabled until Core Organization Configuration is approved");
        }

        UUID observedDesignationId = initial.getDesignationId();
        if (observedDesignationId != null) {
            if (!settings.isDesignationEnabled()) {
                throw new IllegalStateException("Designation management is not enabled for this organization");
            }
            Designation designation = designationRepository
                    .findByTenantIdAndIdForUpdate(tenantId, observedDesignationId)
                    .orElseThrow(() -> new ResourceNotFoundException("Designation not found in organization"));
            if (!designation.isActive()) {
                throw new IllegalStateException("Archived designation cannot be resent on an invitation");
            }
        }

        Invitation existing = invitationRepository
                .findByIdAndTenantIdAndDepartmentIdForUpdate(invitationId, tenantId, departmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found in department"));
        if (!Objects.equals(observedDesignationId, existing.getDesignationId())) {
            throw new IllegalStateException("Invitation designation changed concurrently; retry resend");
        }
        if (existing.getStatus() == InvitationStatus.ACCEPTED) {
            throw new IllegalStateException("Cannot resend an already accepted invitation");
        }
        if (existing.getStatus() == InvitationStatus.CANCELLED) {
            throw new IllegalStateException("Cannot resend a cancelled invitation");
        }

        Instant now = Instant.now();
        existing.cancel(now);
        invitationRepository.save(existing);

        int expiryHours = settings.getInvitationExpiryHours();

        String rawToken = generateToken();
        String tokenHash = sha256(rawToken);
        Invitation resent = invitationRepository.save(new Invitation(
                UUID.randomUUID(),
                tenantId,
                existing.getOrganizationId(),
                existing.getNormalizedEmail(),
                existing.getDisplayName(),
                departmentId,
                existing.getTeamId(),
                existing.getRoleCode(),
                observedDesignationId,
                tokenHash,
                now.plus(expiryHours, ChronoUnit.HOURS),
                actor.actorId(),
                now));

        auditService.recordTenantEvent(tenantId, existing.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Invitation", resent.getId().toString(), "INVITATION_RESENT", "INVITATION_API",
                existing.getNormalizedEmail());

        boolean emailDispatched = dispatchInvitationEmail(
                tenantId, existing.getNormalizedEmail(), existing.getDisplayName(),
                existing.getRoleCode(), rawToken, resent.getExpiresAt());

        return new InvitationResult(resent.getId(), rawToken, resent.getExpiresAt(), emailDispatched);
    }

    @Transactional(readOnly = true)
    public List<Invitation> listByDepartment(UUID tenantId, UUID departmentId, AuthenticatedPrincipal actor) {
        ResourceTargetDescriptor deptTarget = ResourceTargetDescriptor.forDepartment(tenantId, departmentId);
        if (!authorizationEvaluator.hasAccess(actor, "ORG_EMPLOYEE_MANAGE", deptTarget)
                && !authorizationEvaluator.hasAccess(actor, "DEPT_EMPLOYEE_MANAGE", deptTarget)) {
            throw new AccessDeniedException("Insufficient authority to list invitations for this department");
        }
        return invitationRepository.findByTenantIdAndDepartmentId(tenantId, departmentId);
    }

    @Transactional(readOnly = true)
    public List<Invitation> listByDepartment(UUID tenantId, UUID departmentId) {
        return invitationRepository.findByTenantIdAndDepartmentId(tenantId, departmentId);
    }

    private TenantUser persistUserWithCodeRetry(TenantUser user) {
        for (int attempt = 0; attempt < MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            try {
                return identityUserService.saveAndFlush(user);
            } catch (DataIntegrityViolationException ex) {
                String msg = ex.getMessage();
                boolean isCodeCollision = msg != null
                        && msg.toLowerCase(Locale.ROOT).contains("uq_tenant_users_user_code");
                if (isCodeCollision && attempt < MAX_CODE_GENERATION_ATTEMPTS - 1) {
                    log.warn("user_code collision on attempt {}; regenerating", attempt + 1);
                    user.regenerateUserCode();
                } else {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException(
                "Failed to generate unique user_code after " + MAX_CODE_GENERATION_ATTEMPTS + " attempts");
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private String primaryRole(AuthenticatedPrincipal actor) {
        return actor.roles().isEmpty() ? "UNKNOWN" : actor.roles().iterator().next();
    }

    private boolean dispatchInvitationEmail(
            UUID tenantId,
            String email,
            String displayName,
            String roleCode,
            String rawToken,
            Instant expiresAt) {
        if (invitationEmailSender == null) {
            return false;
        }
        try {
            invitationEmailSender.sendInvitationEmail(tenantId, email, displayName, roleCode, rawToken, expiresAt);
            return true;
        } catch (RuntimeException ex) {
            log.warn("Invitation email dispatch failed for tenantId={}: {} - {}",
                    tenantId, ex.getClass().getSimpleName(), ex.getMessage());
            return false;
        }
    }

    public record InvitationResult(UUID invitationId, String token, Instant expiresAt, boolean emailDispatched) {
        public InvitationResult(UUID invitationId, String token, Instant expiresAt) {
            this(invitationId, token, expiresAt, false);
        }
    }
}
