package com.flownexus.modules.identity.api;

import com.flownexus.modules.identity.application.AuthService;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@RestController
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/api/auth/login")
    public AuthService.LoginResult loginTenant(@Valid @RequestBody TenantLoginRequest request) {
        return authService.loginTenant(request.tenantId(), request.email(), request.password());
    }

    @PostMapping("/api/platform/auth/login")
    public AuthService.LoginResult loginPlatform(@Valid @RequestBody PlatformLoginRequest request) {
        return authService.loginPlatform(request.email(), request.password());
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public void logoutTenant(Authentication authentication) {
        AuthenticatedPrincipal principal = TenantContext.requireTenantPrincipal();
        Instant expiresAt = (Instant) authentication.getCredentials();
        authService.revokeToken(principal, expiresAt, "USER_LOGOUT");
    }

    @GetMapping("/api/tenant/me")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public TenantMeResponse tenantMe() {
        AuthenticatedPrincipal principal = TenantContext.requireTenantPrincipal();
        return new TenantMeResponse(
                principal.actorId(),
                principal.tenantId(),
                principal.organizationId(),
                principal.email(),
                principal.roles()
        );
    }

    public record TenantLoginRequest(@NotNull UUID tenantId, @NotBlank @Email String email, @NotBlank String password) {}

    public record PlatformLoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    public record TenantMeResponse(UUID userId, UUID tenantId, UUID organizationId, String email, Set<String> roles) {}
}
