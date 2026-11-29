package com.flownexus.modules.identity.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.identity.domain.RevokedToken;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserRole;
import com.flownexus.modules.identity.infrastructure.RevokedTokenRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.identity.infrastructure.TenantUserRoleRepository;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.modules.platform.domain.PlatformAccount;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final TenantUserRepository userRepository;
    private final TenantUserRoleRepository userRoleRepository;
    private final RevokedTokenRepository revokedTokenRepository;
    private final PlatformOrganizationService platformOrganizationService;
    private final JwtTokenService jwtTokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public AuthService(
            TenantUserRepository userRepository,
            TenantUserRoleRepository userRoleRepository,
            RevokedTokenRepository revokedTokenRepository,
            PlatformOrganizationService platformOrganizationService,
            JwtTokenService jwtTokenService,
            PasswordEncoder passwordEncoder,
            AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.revokedTokenRepository = revokedTokenRepository;
        this.platformOrganizationService = platformOrganizationService;
        this.jwtTokenService = jwtTokenService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional
    public LoginResult loginTenant(UUID tenantId, String email, String rawPassword) {
        if (tenantId == null || !platformOrganizationService.isOrganizationActive(tenantId)) {
            throw new BadCredentialsException("Invalid credentials or inactive organization");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        TenantUser user = userRepository.findByTenantIdAndNormalizedEmail(tenantId, normalized)
                .filter(TenantUser::isActive)
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new BadCredentialsException("Invalid credentials");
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

        return new LoginResult(issued.token(), issued.expiresAt(), PrincipalScope.TENANT.name(), user.getTenantId(), roles);
    }

    @Transactional
    public LoginResult loginPlatform(String email, String rawPassword) {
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

        return new LoginResult(issued.token(), issued.expiresAt(), PrincipalScope.PLATFORM.name(), null, roles);
    }

    @Transactional
    public void revokeToken(AuthenticatedPrincipal principal, Instant expiresAt, String reason) {
        if (!revokedTokenRepository.existsByJti(principal.tokenId())) {
            revokedTokenRepository.save(new RevokedToken(
                    principal.tokenId(),
                    principal.scope().name(),
                    principal.tenantId(),
                    principal.actorId(),
                    expiresAt,
                    Instant.now(),
                    reason
            ));
        }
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
                    .map(user -> user.isActive() && user.getTokenVersion() == principal.tokenVersion())
                    .orElse(false);
        }
        return false;
    }

    public record LoginResult(String accessToken, Instant expiresAt, String scope, UUID tenantId, List<String> roles) {}
}
