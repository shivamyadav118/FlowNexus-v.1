package com.flownexus.modules.identity.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.domain.PasswordResetToken;
import com.flownexus.modules.identity.domain.Permission;
import com.flownexus.modules.identity.domain.RefreshToken;
import com.flownexus.modules.identity.domain.RevokedToken;
import com.flownexus.modules.identity.domain.Role;
import com.flownexus.modules.identity.domain.RolePermission;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.infrastructure.PasswordResetTokenRepository;
import com.flownexus.modules.identity.infrastructure.PermissionRepository;
import com.flownexus.modules.identity.infrastructure.RefreshTokenRepository;
import com.flownexus.modules.identity.infrastructure.RevokedTokenRepository;
import com.flownexus.modules.identity.infrastructure.RolePermissionRepository;
import com.flownexus.modules.identity.infrastructure.RoleRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.sharedkernel.exception.EmailVerificationRequiredException;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {

    private final TenantUserRepository userRepository;
    private final TenantUserRoleRepository userRoleRepository;
    private final RevokedTokenRepository revokedTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final PermissionRepository permissionRepository;
    private final PlatformOrganizationService platformOrganizationService;
    private final JwtTokenService jwtTokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final LoginRateLimiter loginRateLimiter;
    private final PasswordResetEmailSender passwordResetEmailSender;
    private final long refreshTokenTtlDays;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            TenantUserRepository userRepository,
            TenantUserRoleRepository userRoleRepository,
            RevokedTokenRepository revokedTokenRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            RoleRepository roleRepository,
            RolePermissionRepository rolePermissionRepository,
            PermissionRepository permissionRepository,
            PlatformOrganizationService platformOrganizationService,
            JwtTokenService jwtTokenService,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            LoginRateLimiter loginRateLimiter,
            PasswordResetEmailSender passwordResetEmailSender,
            @Value("${flownexus.security.refresh-token-ttl-days:7}") long refreshTokenTtlDays
    ) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.revokedTokenRepository = revokedTokenRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.roleRepository = roleRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.permissionRepository = permissionRepository;
        this.platformOrganizationService = platformOrganizationService;
        this.jwtTokenService = jwtTokenService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.loginRateLimiter = loginRateLimiter;
        this.passwordResetEmailSender = passwordResetEmailSender;
        this.refreshTokenTtlDays = refreshTokenTtlDays;
    }

    @Transactional(readOnly = true)
    public IdentifiedOrganization identifyOrganization(String orgCode) {
        return identifyOrganization(orgCode, null);
    }

    @Transactional(readOnly = true)
    public IdentifiedOrganization identifyOrganization(String orgCode, String clientIp) {
        String normalized = orgCode == null ? "" : orgCode.trim().toUpperCase(Locale.ROOT);
        loginRateLimiter.checkIpAndIdentifier(clientIp, "IDENTIFY", normalized);
        Organization org = platformOrganizationService.findActiveOrganizationByCode(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found or inactive"));
        return new IdentifiedOrganization(org.getTenantId(), org.getId(), org.getOrgCode(), org.getName());
    }

    @Transactional(noRollbackFor = {BadCredentialsException.class, EmailVerificationRequiredException.class})
    public LoginResult loginTenant(UUID tenantId, String userId, String rawPassword) {
        return loginTenant(tenantId, userId, rawPassword, null);
    }

    @Transactional(noRollbackFor = {BadCredentialsException.class, EmailVerificationRequiredException.class})
    public LoginResult loginTenant(UUID tenantId, String userId, String rawPassword, String clientIp) {
        String normalizedCode = TenantUser.normalizeUserCode(userId);
        loginRateLimiter.checkIpAndIdentifier(clientIp, "TENANT_LOGIN", tenantId + ":" + normalizedCode);

        if (tenantId == null || !platformOrganizationService.isOrganizationActive(tenantId)) {
            throw new BadCredentialsException("Invalid credentials or inactive organization");
        }
        TenantUser user = userRepository.findByTenantIdAndUserCode(tenantId, normalizedCode)
                .filter(TenantUser::isActive)
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new BadCredentialsException("Invalid credentials");
        }

        if (!user.isEmailVerified()) {
            throw new EmailVerificationRequiredException(
                    "Email verification is required before signing in. Please verify your email address or request a new verification link."
            );
        }

        List<String> roles = userRoleRepository.findByTenantIdAndUserId(tenantId, user.getId()).stream()
                .map(TenantUserRole::getRoleCode)
                .toList();

        JwtTokenService.IssuedToken issued = jwtTokenService.issueTenantToken(
                user.getId(),
                user.getTenantId(),
                user.getOrganizationId(),
                user.getNormalizedEmail(),
                roles,
                user.getTokenVersion()
        );
        IssuedRefresh refresh = createRefreshToken(PrincipalScope.TENANT, user.getTenantId(), user.getId(), UUID.randomUUID());

        auditService.recordTenantEvent(
                user.getTenantId(),
                user.getOrganizationId(),
                user.getId(),
                String.join(",", roles),
                "TenantUser",
                user.getId().toString(),
                "TENANT_LOGIN",
                "IDENTITY_API",
                null
        );

        return new LoginResult(
                issued.token(),
                issued.expiresAt(),
                refresh.rawToken(),
                refresh.expiresAt(),
                PrincipalScope.TENANT.name(),
                user.getTenantId(),
                roles
        );
    }

    @Transactional
    public LoginResult loginPlatform(String email, String rawPassword) {
        return loginPlatform(email, rawPassword, null);
    }

    @Transactional
    public LoginResult loginPlatform(String email, String rawPassword, String clientIp) {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        loginRateLimiter.checkIpAndIdentifier(clientIp, "PLATFORM_LOGIN", normalized);

        PlatformAccount account = platformOrganizationService.findActiveAccountByEmail(email)
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

        if (!passwordEncoder.matches(rawPassword, account.getPasswordHash())) {
            throw new BadCredentialsException("Invalid credentials");
        }

        List<String> roles = platformOrganizationService.getAccountRoles(account.getId());
        JwtTokenService.IssuedToken issued = jwtTokenService.issuePlatformToken(
                account.getId(),
                account.getNormalizedEmail(),
                roles,
                account.getTokenVersion()
        );
        IssuedRefresh refresh = createRefreshToken(PrincipalScope.PLATFORM, null, account.getId(), UUID.randomUUID());

        auditService.recordPlatformEvent(
                null,
                null,
                account.getId(),
                String.join(",", roles),
                "PlatformAccount",
                account.getId().toString(),
                "PLATFORM_LOGIN",
                "PLATFORM_AUTH_API",
                null
        );

        return new LoginResult(
                issued.token(),
                issued.expiresAt(),
                refresh.rawToken(),
                refresh.expiresAt(),
                PrincipalScope.PLATFORM.name(),
                null,
                roles
        );
    }

    @Transactional(noRollbackFor = {BadCredentialsException.class, EmailVerificationRequiredException.class})
    public LoginResult refresh(String rawRefreshToken) {
        return refresh(rawRefreshToken, null);
    }

    @Transactional(noRollbackFor = {BadCredentialsException.class, EmailVerificationRequiredException.class})
    public LoginResult refresh(String rawRefreshToken, PrincipalScope expectedScope) {
        String tokenHash = sha256(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new BadCredentialsException("Invalid refresh token"));

        PrincipalScope scope = PrincipalScope.valueOf(existing.getScope());
        if (expectedScope != null && scope != expectedScope) {
            throw new BadCredentialsException("Refresh token scope mismatch");
        }

        Instant now = Instant.now();
        if (existing.getRevokedAt() != null) {
            List<RefreshToken> familyTokens = refreshTokenRepository.findByFamilyIdAndRevokedAtIsNull(existing.getFamilyId());
            for (RefreshToken member : familyTokens) {
                member.revoke(now, "TOKEN_REUSE_DETECTED", null);
                refreshTokenRepository.save(member);
            }
            if (scope == PrincipalScope.PLATFORM) {
                auditService.recordPlatformEvent(null, null, existing.getActorId(), "PLATFORM",
                        "RefreshToken", existing.getFamilyId().toString(), "TOKEN_REUSE_DETECTED", "IDENTITY_API", null);
            } else if (existing.getTenantId() != null) {
                auditService.recordTenantEvent(existing.getTenantId(), null, existing.getActorId(), "TENANT",
                        "RefreshToken", existing.getFamilyId().toString(), "TOKEN_REUSE_DETECTED", "IDENTITY_API", null);
            }
            throw new BadCredentialsException("Refresh token reuse detected");
        }

        if (!existing.isActiveAt(now)) {
            throw new BadCredentialsException("Refresh token expired");
        }

        if (scope == PrincipalScope.PLATFORM) {
            PlatformAccount account = platformOrganizationService.findActiveAccountById(existing.getActorId())
                    .orElseThrow(() -> new BadCredentialsException("Account is inactive"));
            List<String> roles = platformOrganizationService.getAccountRoles(account.getId());
            JwtTokenService.IssuedToken issued = jwtTokenService.issuePlatformToken(
                    account.getId(), account.getNormalizedEmail(), roles, account.getTokenVersion()
            );
            IssuedRefresh rotated = createRefreshToken(PrincipalScope.PLATFORM, null, account.getId(), existing.getFamilyId());
            existing.revoke(now, "ROTATED", rotated.id());
            refreshTokenRepository.save(existing);

            return new LoginResult(
                    issued.token(), issued.expiresAt(), rotated.rawToken(), rotated.expiresAt(),
                    PrincipalScope.PLATFORM.name(), null, roles
            );
        }

        if (existing.getTenantId() == null || !platformOrganizationService.isOrganizationActive(existing.getTenantId())) {
            throw new BadCredentialsException("Organization is inactive");
        }

        TenantUser user = userRepository.findByIdAndTenantId(existing.getActorId(), existing.getTenantId())
                .filter(TenantUser::isActive)
                .orElseThrow(() -> new BadCredentialsException("User is inactive"));

        if (!user.isEmailVerified()) {
            throw new EmailVerificationRequiredException(
                    "Email verification is required before refreshing your session."
            );
        }

        List<String> roles = userRoleRepository.findByTenantIdAndUserId(user.getTenantId(), user.getId()).stream()
                .map(TenantUserRole::getRoleCode)
                .toList();

        JwtTokenService.IssuedToken issued = jwtTokenService.issueTenantToken(
                user.getId(), user.getTenantId(), user.getOrganizationId(),
                user.getNormalizedEmail(), roles, user.getTokenVersion()
        );
        IssuedRefresh rotated = createRefreshToken(PrincipalScope.TENANT, user.getTenantId(), user.getId(), existing.getFamilyId());
        existing.revoke(now, "ROTATED", rotated.id());
        refreshTokenRepository.save(existing);

        return new LoginResult(
                issued.token(), issued.expiresAt(), rotated.rawToken(), rotated.expiresAt(),
                PrincipalScope.TENANT.name(), user.getTenantId(), roles
        );
    }

    @Transactional
    public Optional<String> requestPasswordReset(String orgCode, String email) {
        return requestPasswordReset(orgCode, email, null);
    }

    @Transactional
    public Optional<String> requestPasswordReset(String orgCode, String email, String clientIp) {
        String normalizedOrg = orgCode == null ? "" : orgCode.trim().toUpperCase(Locale.ROOT);
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        loginRateLimiter.checkIpAndIdentifier(clientIp, "PWD_RESET", normalizedOrg + ":" + normalizedEmail);

        Optional<Organization> orgOpt = platformOrganizationService.findActiveOrganizationByCode(normalizedOrg);
        if (orgOpt.isEmpty()) {
            return Optional.empty();
        }
        Organization org = orgOpt.get();
        Optional<TenantUser> userOpt = userRepository.findByTenantIdAndNormalizedEmail(org.getTenantId(), normalizedEmail)
                .filter(TenantUser::isActive);
        if (userOpt.isEmpty()) {
            return Optional.empty();
        }

        TenantUser user = userOpt.get();
        Instant now = Instant.now();
        Instant expiresAt = now.plus(1, ChronoUnit.HOURS);
        String rawToken = generateOpaqueToken();
        passwordResetTokenRepository.save(new PasswordResetToken(
                UUID.randomUUID(),
                sha256(rawToken),
                org.getTenantId(),
                user.getId(),
                expiresAt,
                now
        ));

        passwordResetEmailSender.sendPasswordReset(org, user, rawToken, expiresAt);

        auditService.recordTenantEvent(
                org.getTenantId(),
                org.getId(),
                user.getId(),
                "SELF",
                "TenantUser",
                user.getId().toString(),
                "PASSWORD_RESET_REQUESTED",
                "IDENTITY_API",
                null
        );

        return Optional.of(rawToken);
    }

    @Transactional
    public void confirmPasswordReset(String rawToken, String newPassword) {
        if (newPassword == null || newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must not exceed 72 UTF-8 bytes");
        }
        PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenHash(sha256(rawToken))
                .orElseThrow(() -> new BadCredentialsException("Invalid or expired password reset token"));

        Instant now = Instant.now();
        if (!resetToken.isValidAt(now)) {
            throw new BadCredentialsException("Invalid or expired password reset token");
        }

        if (!platformOrganizationService.isOrganizationActive(resetToken.getTenantId())) {
            throw new BadCredentialsException("Organization is inactive");
        }

        TenantUser user = userRepository.findByIdAndTenantId(resetToken.getUserId(), resetToken.getTenantId())
                .filter(TenantUser::isActive)
                .orElseThrow(() -> new BadCredentialsException("Account is inactive"));

        user.changePasswordHash(passwordEncoder.encode(newPassword), now);
        userRepository.save(user);

        resetToken.markUsed(now);
        passwordResetTokenRepository.save(resetToken);

        revokeAllRefreshTokensForActor(user.getId(), PrincipalScope.TENANT, "PASSWORD_RESET", now);

        auditService.recordTenantEvent(
                user.getTenantId(),
                user.getOrganizationId(),
                user.getId(),
                "SELF",
                "TenantUser",
                user.getId().toString(),
                "PASSWORD_RESET_COMPLETED",
                "IDENTITY_API",
                null
        );
    }

    @Transactional
    public void logoutAll(AuthenticatedPrincipal principal, Instant expiresAt, String reason) {
        if (principal.isTenant()) {
            userRepository.findByIdAndTenantId(principal.actorId(), principal.tenantId()).ifPresent(u -> {
                u.bumpTokenVersion(Instant.now());
                userRepository.save(u);
            });
        }
        revokeToken(principal, expiresAt, reason);
    }

    @Transactional
    public void revokeToken(AuthenticatedPrincipal principal, Instant expiresAt, String reason) {
        Instant now = Instant.now();
        if (!revokedTokenRepository.existsByJti(principal.tokenId())) {
            revokedTokenRepository.save(new RevokedToken(
                    principal.tokenId(),
                    principal.scope().name(),
                    principal.tenantId(),
                    principal.actorId(),
                    expiresAt,
                    now,
                    reason
            ));
        }
        revokeAllRefreshTokensForActor(principal.actorId(), principal.scope(), reason, now);
    }

    @Transactional(readOnly = true)
    public boolean isPrincipalActive(AuthenticatedPrincipal principal) {
        if (principal.tokenId() == null || revokedTokenRepository.existsByJti(principal.tokenId())) {
            return false;
        }
        if (principal.isPlatform()) {
            return platformOrganizationService.findActiveAccountByEmail(principal.email())
                    .map(acc -> acc.getTokenVersion() == principal.tokenVersion())
                    .orElse(false);
        }
        if (principal.isTenant()) {
            if (!platformOrganizationService.isOrganizationActive(principal.tenantId())) {
                return false;
            }
            return userRepository.findByIdAndTenantId(principal.actorId(), principal.tenantId())
                    .map(user -> user.isActive() && user.isEmailVerified() && user.getTokenVersion() == principal.tokenVersion())
                    .orElse(false);
        }
        return false;
    }

    @Transactional(readOnly = true)
    public Set<String> resolvePermissions(AuthenticatedPrincipal principal) {
        if (principal.roles() == null || principal.roles().isEmpty()) {
            return Set.of();
        }
        Set<UUID> roleIds = new LinkedHashSet<>();
        for (String roleCode : principal.roles()) {
            if (principal.isPlatform()) {
                roleRepository.findByScopeAndTenantIdIsNullAndCode(PrincipalScope.PLATFORM.name(), roleCode)
                        .map(Role::getId)
                        .ifPresent(roleIds::add);
            } else if (principal.isTenant()) {
                roleRepository.findByTenantIdAndCode(principal.tenantId(), roleCode)
                        .or(() -> roleRepository.findByScopeAndTenantIdIsNullAndCode(PrincipalScope.TENANT.name(), roleCode))
                        .map(Role::getId)
                        .ifPresent(roleIds::add);
            }
        }
        if (roleIds.isEmpty()) {
            return Set.of();
        }
        List<RolePermission> mappings = rolePermissionRepository.findByRoleIdIn(List.copyOf(roleIds));
        if (mappings.isEmpty()) {
            return Set.of();
        }
        Set<UUID> permIds = new LinkedHashSet<>();
        for (RolePermission rp : mappings) {
            permIds.add(rp.getPermissionId());
        }
        Set<String> codes = new LinkedHashSet<>();
        for (Permission p : permissionRepository.findAllById(permIds)) {
            codes.add(p.getCode());
        }
        return Set.copyOf(codes);
    }

    private void revokeAllRefreshTokensForActor(UUID actorId, PrincipalScope scope, String reason, Instant now) {
        List<RefreshToken> activeTokens = refreshTokenRepository.findByActorIdAndScopeAndRevokedAtIsNull(actorId, scope.name());
        for (RefreshToken token : activeTokens) {
            token.revoke(now, reason, null);
            refreshTokenRepository.save(token);
        }
    }

    private IssuedRefresh createRefreshToken(PrincipalScope scope, UUID tenantId, UUID actorId, UUID familyId) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(refreshTokenTtlDays, ChronoUnit.DAYS);
        String raw = generateOpaqueToken();
        UUID id = UUID.randomUUID();
        refreshTokenRepository.save(new RefreshToken(
                id,
                sha256(raw),
                familyId,
                scope.name(),
                tenantId,
                actorId,
                expiresAt,
                now
        ));
        return new IssuedRefresh(id, raw, expiresAt);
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

    private record IssuedRefresh(UUID id, String rawToken, Instant expiresAt) {}

    public record IdentifiedOrganization(UUID tenantId, UUID organizationId, String orgCode, String name) {}

    public record LoginResult(
            String accessToken,
            Instant expiresAt,
            @JsonIgnore String refreshToken,
            Instant refreshExpiresAt,
            String scope,
            UUID tenantId,
            List<String> roles
    ) {}
}
