package com.flownexus.modules.identity.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.domain.EmailVerificationToken;
import com.flownexus.modules.identity.domain.EmailVerificationTokenStatus;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.infrastructure.EmailVerificationTokenRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.sharedkernel.exception.RateLimitExceededException;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.beans.factory.annotation.Value;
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
import java.util.Optional;
import java.util.UUID;

@Service
public class EmailVerificationService {

    private final EmailVerificationTokenRepository tokenRepository;
    private final TenantUserRepository userRepository;
    private final PlatformOrganizationService platformOrganizationService;
    private final EmailVerificationEmailSender emailSender;
    private final LoginRateLimiter loginRateLimiter;
    private final AuditService auditService;
    private final long expiryHours;
    private final long resendCooldownSeconds;
    private final SecureRandom secureRandom = new SecureRandom();

    public EmailVerificationService(
            EmailVerificationTokenRepository tokenRepository,
            TenantUserRepository userRepository,
            PlatformOrganizationService platformOrganizationService,
            EmailVerificationEmailSender emailSender,
            LoginRateLimiter loginRateLimiter,
            AuditService auditService,
            @Value("${flownexus.security.email-verification-expiry-hours:24}") long expiryHours,
            @Value("${flownexus.security.email-verification-resend-cooldown-seconds:60}") long resendCooldownSeconds
    ) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.platformOrganizationService = platformOrganizationService;
        this.emailSender = emailSender;
        this.loginRateLimiter = loginRateLimiter;
        this.auditService = auditService;
        this.expiryHours = Math.max(1, expiryHours);
        this.resendCooldownSeconds = Math.max(1, resendCooldownSeconds);
    }

    @Transactional
    public void issueAndSendVerification(TenantUser user, Organization organization) {
        Instant now = Instant.now();
        revokePendingTokens(user.getId());

        String rawToken = generateOpaqueToken();
        Instant expiresAt = now.plus(expiryHours, ChronoUnit.HOURS);

        tokenRepository.save(new EmailVerificationToken(
                UUID.randomUUID(),
                user.getTenantId(),
                user.getOrganizationId(),
                user.getId(),
                user.getNormalizedEmail(),
                sha256(rawToken),
                expiresAt,
                now
        ));

        emailSender.sendVerificationEmail(organization, user, rawToken, expiryHours, expiresAt);
    }

    @Transactional
    public VerifyEmailResult verifyEmail(String rawToken, String clientIp) {
        loginRateLimiter.checkAndRecord("EMAIL_VERIFY:" + (clientIp == null ? "unknown" : clientIp));
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Verification token is required");
        }

        String tokenHash = sha256(rawToken.trim());
        Instant now = Instant.now();

        EmailVerificationToken token = tokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ResourceNotFoundException("Invalid verification link"));

        TenantUser user = userRepository.findByIdAndTenantIdForUpdate(token.getUserId(), token.getTenantId())
                .orElseThrow(() -> new ResourceNotFoundException("User account not found"));

        int updated = tokenRepository.consumeIfPendingAndValid(tokenHash, now);
        if (updated == 0) {
            EmailVerificationToken existing = tokenRepository.findByTokenHash(tokenHash)
                    .orElseThrow(() -> new ResourceNotFoundException("Invalid verification link"));
            if (existing.getStatus() == EmailVerificationTokenStatus.USED) {
                throw new IllegalStateException("Verification link has already been used");
            }
            if (existing.getStatus() == EmailVerificationTokenStatus.REVOKED) {
                throw new IllegalStateException("Verification link has been revoked");
            }
            throw new IllegalStateException("Verification link has expired");
        }

        if (!user.isActive()) {
            throw new IllegalStateException("Account is deactivated and cannot be verified");
        }
        if (!user.getNormalizedEmail().equalsIgnoreCase(token.getNormalizedEmail())) {
            throw new IllegalStateException("Verification link no longer matches the current account email");
        }

        Organization org = platformOrganizationService.findByTenantId(token.getTenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

        user.markEmailVerified(now);
        userRepository.save(user);

        auditService.recordTenantEvent(
                user.getTenantId(),
                user.getOrganizationId(),
                user.getId(),
                RoleConstants.TENANT_EMPLOYEE,
                "TenantUser",
                user.getId().toString(),
                "EMAIL_VERIFIED",
                "EMAIL_VERIFICATION_API",
                null
        );

        return new VerifyEmailResult(
                true,
                user.getNormalizedEmail(),
                org.getOrgCode(),
                user.getEmailVerifiedAt(),
                org.getStatus().name()
        );
    }

    @Transactional
    public void resendVerification(String orgCode, String email, String clientIp) {
        loginRateLimiter.checkAndRecord("EMAIL_VERIFY_RESEND:" + (clientIp == null ? "unknown" : clientIp));
        if (orgCode == null || orgCode.isBlank() || email == null || email.isBlank()) {
            return;
        }

        String normalizedCode = orgCode.trim().toUpperCase(Locale.ROOT);
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);

        Optional<Organization> orgOpt = platformOrganizationService.findByOrgCode(normalizedCode);
        if (orgOpt.isEmpty()) {
            return;
        }
        Organization org = orgOpt.get();

        Optional<TenantUser> userOpt = userRepository.findByTenantIdAndNormalizedEmail(org.getTenantId(), normalizedEmail);
        if (userOpt.isEmpty()) {
            return;
        }
        TenantUser user = userOpt.get();
        if (!user.isActive() || user.isEmailVerified()) {
            return;
        }

        Instant now = Instant.now();
        Optional<EmailVerificationToken> latestOpt = tokenRepository.findTopByUserIdOrderByCreatedAtDesc(user.getId());
        if (latestOpt.isPresent() && now.isBefore(latestOpt.get().getCreatedAt().plusSeconds(resendCooldownSeconds))) {
            throw new RateLimitExceededException("Please wait before requesting another verification email");
        }

        issueAndSendVerification(user, org);

        auditService.recordTenantEvent(
                user.getTenantId(),
                user.getOrganizationId(),
                user.getId(),
                RoleConstants.TENANT_EMPLOYEE,
                "TenantUser",
                user.getId().toString(),
                "EMAIL_VERIFICATION_RESENT",
                "EMAIL_VERIFICATION_API",
                null
        );
    }

    @Transactional
    public void changeEmailAndRequireVerification(TenantUser user, Organization org, String newEmail) {
        if (newEmail == null || newEmail.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        String normalized = newEmail.trim().toLowerCase(Locale.ROOT);
        TenantUser lockedUser = userRepository.findByIdAndTenantIdForUpdate(user.getId(), user.getTenantId())
                .orElseThrow(() -> new ResourceNotFoundException("User account not found"));
        if (normalized.equals(lockedUser.getNormalizedEmail())) {
            return;
        }
        userRepository.findByTenantIdAndNormalizedEmail(lockedUser.getTenantId(), normalized)
                .filter(existing -> !existing.getId().equals(lockedUser.getId()))
                .ifPresent(existing -> {
                    throw new IllegalStateException("Email already in use in this organization");
                });

        Instant now = Instant.now();
        revokePendingTokens(lockedUser.getId());
        lockedUser.changeEmail(normalized, now);
        userRepository.save(lockedUser);
        issueAndSendVerification(lockedUser, org);

        auditService.recordTenantEvent(
                lockedUser.getTenantId(),
                lockedUser.getOrganizationId(),
                lockedUser.getId(),
                RoleConstants.TENANT_EMPLOYEE,
                "TenantUser",
                lockedUser.getId().toString(),
                "EMAIL_CHANGED_VERIFICATION_REQUIRED",
                "EMAIL_VERIFICATION_API",
                null
        );
    }

    @Transactional(readOnly = true)
    public VerificationStatusResult getVerificationStatus(UUID tenantId, UUID userId) {
        TenantUser user = userRepository.findByIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("User account not found"));
        Organization org = platformOrganizationService.findByTenantId(tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        return new VerificationStatusResult(
                user.isEmailVerified(),
                user.getEmailVerifiedAt(),
                user.getStatus().name(),
                org.getStatus().name()
        );
    }

    private void revokePendingTokens(UUID userId) {
        List<EmailVerificationToken> pending = tokenRepository.findAllByUserIdAndStatus(
                userId, EmailVerificationTokenStatus.PENDING);
        for (EmailVerificationToken token : pending) {
            token.revoke();
            tokenRepository.save(token);
        }
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    public record VerifyEmailResult(
            boolean emailVerified,
            String email,
            String orgCode,
            Instant emailVerifiedAt,
            String organizationStatus
    ) {}

    public record VerificationStatusResult(
            boolean emailVerified,
            Instant emailVerifiedAt,
            String userStatus,
            String organizationStatus
    ) {}
}
