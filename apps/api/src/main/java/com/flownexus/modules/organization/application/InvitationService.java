package com.flownexus.modules.organization.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.organization.domain.Invitation;
import com.flownexus.modules.organization.domain.InvitationStatus;
import com.flownexus.modules.organization.domain.MembershipHistory;
import com.flownexus.modules.organization.domain.OrganizationSettings;
import com.flownexus.modules.organization.infrastructure.InvitationRepository;
import com.flownexus.modules.organization.infrastructure.MembershipHistoryRepository;
import com.flownexus.modules.organization.infrastructure.OrganizationSettingsRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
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

    private final InvitationRepository invitationRepository;
    private final IdentityUserService identityUserService;
    private final MembershipHistoryRepository membershipHistoryRepository;
    private final OrganizationSettingsRepository settingsRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final SecureRandom secureRandom = new SecureRandom();

    public InvitationService(
            InvitationRepository invitationRepository,
            IdentityUserService identityUserService,
            MembershipHistoryRepository membershipHistoryRepository,
            OrganizationSettingsRepository settingsRepository,
            PasswordEncoder passwordEncoder,
            AuditService auditService
    ) {
        this.invitationRepository = invitationRepository;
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
                displayName.trim(), departmentId, teamId, roleCode,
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

        UUID userId = UUID.randomUUID();
        TenantUser user = identityUserService.createUser(
                userId, tenantId, organizationId,
                invitation.getNormalizedEmail(),
                passwordEncoder.encode(password),
                invitation.getDisplayName(),
                TenantUserStatus.ACTIVE,
                now
        );

        identityUserService.flush();
        identityUserService.assignRole(tenantId, userId, invitation.getRoleCode());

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

    @Transactional(readOnly = true)
    public List<Invitation> listByDepartment(UUID tenantId, UUID departmentId) {
        return invitationRepository.findByTenantIdAndDepartmentId(tenantId, departmentId);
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
