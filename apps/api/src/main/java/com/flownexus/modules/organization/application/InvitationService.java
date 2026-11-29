package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.domain.Invitation;
import com.flownexus.modules.organization.domain.InvitationStatus;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.infrastructure.DepartmentRepository;
import com.flownexus.modules.organization.infrastructure.InvitationRepository;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.UUID;

@Service
public class InvitationService {

    private static final Logger log = LoggerFactory.getLogger(InvitationService.class);
    private static final int MAX_CODE_GENERATION_ATTEMPTS = 3;

    private final InvitationRepository invitationRepository;
    private final DepartmentRepository departmentRepository;
    private final IdentityUserService identityUserService;
    private final MembershipHistoryRepository membershipHistoryRepository;
    private final OrganizationSettingsRepository settingsRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final SecureRandom secureRandom = new SecureRandom();

    public InvitationService(
            InvitationRepository invitationRepository,
            DepartmentRepository departmentRepository,
            IdentityUserService identityUserService,
            MembershipHistoryRepository membershipHistoryRepository,
            OrganizationSettingsRepository settingsRepository,
            PasswordEncoder passwordEncoder,
            AuditService auditService
    ) {
        this.invitationRepository = invitationRepository;
        this.departmentRepository = departmentRepository;
        this.identityUserService = identityUserService;
        this.membershipHistoryRepository = membershipHistoryRepository;
        this.settingsRepository = settingsRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional
    public InvitationResult invite(
            UUID tenantId, UUID organizationId, String email,
            String displayName, UUID departmentId, UUID teamId, String roleCode,
            AuthenticatedPrincipal actor
    ) {
        departmentRepository.findByIdAndTenantId(departmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Department not found in organization"));

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        boolean isDeptManager = actor.roles().contains(RoleConstants.TENANT_DEPT_MANAGER);
        if (!isOrgAdmin) {
            if (!isDeptManager) {
                throw new AccessDeniedException("Insufficient authority to invite employees");
            }
            UUID managerDeptId = identityUserService.findByIdAndTenantId(actor.actorId(), tenantId)
                    .map(TenantUser::getPrimaryDepartmentId)
                    .orElse(null);
            if (managerDeptId == null || !managerDeptId.equals(departmentId)) {
                throw new AccessDeniedException("Department Manager may only invite employees into their own department");
            }
        }

        String normalizedRole = roleCode == null ? "" : roleCode.trim().toUpperCase(Locale.ROOT);
        var validRole = identityUserService.findTenantRoleByCode(tenantId, normalizedRole)
                .orElseThrow(() -> new AccessDeniedException("Invalid or unauthorized role: " + normalizedRole));

        if (!isOrgAdmin && identityUserService.isPrivilegedTenantRole(tenantId, validRole.getCode())) {
            throw new AccessDeniedException("Insufficient authority to grant privileged role: " + validRole.getCode());
        }

        String normalized = email.trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();

        invitationRepository.findByTenantIdAndNormalizedEmailAndStatus(tenantId, normalized, InvitationStatus.PENDING)
                .ifPresent(existing -> {
                    existing.cancel(now);
                    invitationRepository.save(existing);
                });

        int expiryHours = settingsRepository.findByTenantId(tenantId)
                .map(OrganizationSettings::getInvitationExpiryHours)
                .orElse(72);

        String rawToken = generateToken();
        String tokenHash = sha256(rawToken);

        Invitation invitation = invitationRepository.save(new Invitation(
                UUID.randomUUID(), tenantId, organizationId, normalized,
                displayName.trim(), departmentId, teamId, validRole.getCode(),
                tokenHash, now.plus(expiryHours, ChronoUnit.HOURS), actor.actorId(), now
        ));

        auditService.recordTenantEvent(tenantId, organizationId, actor.actorId(), primaryRole(actor),
                "Invitation", invitation.getId().toString(), "INVITATION_SENT", "INVITATION_API", normalized);

        return new InvitationResult(invitation.getId(), rawToken, invitation.getExpiresAt());
    }

    @Transactional
    public TenantUser acceptInvitation(String rawToken, String password) {
        String tokenHash = sha256(rawToken);
        Invitation invitation = invitationRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found or already used"));

        Instant now = Instant.now();
        if (!invitation.isPendingAndValid(now)) {
            throw new IllegalStateException("Invitation has expired or is no longer valid");
        }

        UUID tenantId = invitation.getTenantId();
        UUID organizationId = invitation.getOrganizationId();

        if (identityUserService.findByTenantIdAndEmail(tenantId, invitation.getNormalizedEmail()).isPresent()) {
            throw new IllegalStateException("Account already exists for this email in the organization");
        }

        identityUserService.findTenantRoleByCode(tenantId, invitation.getRoleCode())
                .orElseThrow(() -> new AccessDeniedException("Invitation role is no longer valid in this organization"));

        UUID userId = UUID.randomUUID();
        TenantUser user = persistUserWithCodeRetry(new TenantUser(
                userId, tenantId, organizationId,
                invitation.getNormalizedEmail(),
                passwordEncoder.encode(password),
                invitation.getDisplayName(),
                TenantUserStatus.ACTIVE,
                now
        ));

        identityUserService.assignRole(tenantId, userId, invitation.getRoleCode(), invitation.getDepartmentId(), invitation.getInvitedBy());

        membershipHistoryRepository.save(new MembershipHistory(
                UUID.randomUUID(), tenantId, userId,
                invitation.getDepartmentId(), invitation.getTeamId(),
                now, invitation.getInvitedBy(), "Initial membership via invitation"
        ));

        invitation.accept(now);
        invitationRepository.save(invitation);

        auditService.recordTenantEvent(tenantId, organizationId, userId, invitation.getRoleCode(),
                "TenantUser", userId.toString(), "INVITATION_ACCEPTED", "INVITATION_API", null);

        return user;
    }

    @Transactional
    public InvitationResult resendInvitation(UUID tenantId, UUID departmentId, UUID invitationId, AuthenticatedPrincipal actor) {
        Invitation existing = invitationRepository.findById(invitationId)
                .filter(inv -> inv.getTenantId().equals(tenantId) && inv.getDepartmentId().equals(departmentId))
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found in department"));

        boolean isOrgAdmin = actor.roles().contains(RoleConstants.TENANT_ORG_ADMIN);
        boolean isDeptManager = actor.roles().contains(RoleConstants.TENANT_DEPT_MANAGER);
        if (!isOrgAdmin) {
            if (!isDeptManager) {
                throw new AccessDeniedException("Insufficient authority to resend invitation");
            }
            UUID managerDeptId = identityUserService.findByIdAndTenantId(actor.actorId(), tenantId)
                    .map(TenantUser::getPrimaryDepartmentId)
                    .orElse(null);
            if (managerDeptId == null || !managerDeptId.equals(departmentId)) {
                throw new AccessDeniedException("Department Manager may only resend invitations for their own department");
            }
        }

        if (existing.getStatus() == InvitationStatus.ACCEPTED) {
            throw new IllegalStateException("Cannot resend an already accepted invitation");
        }

        Instant now = Instant.now();
        existing.cancel(now);
        invitationRepository.save(existing);

        int expiryHours = settingsRepository.findByTenantId(tenantId)
                .map(OrganizationSettings::getInvitationExpiryHours)
                .orElse(72);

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
                tokenHash,
                now.plus(expiryHours, ChronoUnit.HOURS),
                actor.actorId(),
                now
        ));

        auditService.recordTenantEvent(tenantId, existing.getOrganizationId(), actor.actorId(), primaryRole(actor),
                "Invitation", resent.getId().toString(), "INVITATION_RESENT", "INVITATION_API", existing.getNormalizedEmail());

        return new InvitationResult(resent.getId(), rawToken, resent.getExpiresAt());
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
                boolean isCodeCollision = msg != null && msg.toLowerCase(Locale.ROOT).contains("uq_tenant_users_user_code");
                if (isCodeCollision && attempt < MAX_CODE_GENERATION_ATTEMPTS - 1) {
                    log.warn("user_code collision on attempt {}; regenerating", attempt + 1);
                    user.regenerateUserCode();
                } else {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Failed to generate unique user_code after " + MAX_CODE_GENERATION_ATTEMPTS + " attempts");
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

    public record InvitationResult(UUID invitationId, String token, Instant expiresAt) {}
}
