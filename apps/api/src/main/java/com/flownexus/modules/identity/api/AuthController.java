package com.flownexus.modules.identity.api;

import com.flownexus.modules.identity.application.AuthService;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@RestController
public class AuthController {

    private static final String REFRESH_COOKIE_NAME = "fn_refresh";

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/api/auth/identify-organization")
    public AuthService.IdentifiedOrganization identifyOrganization(
            @Valid @RequestBody IdentifyOrgRequest request,
            HttpServletRequest servletReq
    ) {
        return authService.identifyOrganization(request.orgCode(), extractClientIp(servletReq));
    }

    @PostMapping("/api/auth/login")
    public AuthService.LoginResult loginTenant(
            @Valid @RequestBody TenantLoginRequest request,
            HttpServletRequest servletReq,
            HttpServletResponse servletRes
    ) {
        AuthService.LoginResult result = authService.loginTenant(
                request.tenantId(), request.email(), request.password(), extractClientIp(servletReq)
        );
        writeRefreshCookie(servletReq, servletRes, result.refreshToken(), result.refreshExpiresAt());
        return result;
    }

    @PostMapping("/api/platform/auth/login")
    public AuthService.LoginResult loginPlatform(
            @Valid @RequestBody PlatformLoginRequest request,
            HttpServletRequest servletReq,
            HttpServletResponse servletRes
    ) {
        AuthService.LoginResult result = authService.loginPlatform(
                request.email(), request.password(), extractClientIp(servletReq)
        );
        writeRefreshCookie(servletReq, servletRes, result.refreshToken(), result.refreshExpiresAt());
        return result;
    }

    @PostMapping("/api/auth/refresh")
    public AuthService.LoginResult refresh(
            @RequestBody(required = false) RefreshRequest request,
            HttpServletRequest servletReq,
            HttpServletResponse servletRes
    ) {
        String bodyToken = request == null ? null : request.refreshToken();
        String tokenToUse = (bodyToken != null && !bodyToken.isBlank())
                ? bodyToken.trim()
                : readCookieRefreshToken(servletReq);

        if (tokenToUse == null || tokenToUse.isBlank()) {
            throw new BadCredentialsException("Missing refresh token");
        }
        AuthService.LoginResult result = authService.refresh(tokenToUse);
        writeRefreshCookie(servletReq, servletRes, result.refreshToken(), result.refreshExpiresAt());
        return result;
    }

    @PostMapping("/api/auth/forgot-password")
    public MessageResponse forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest servletReq
    ) {
        authService.requestPasswordReset(request.orgCode(), request.email(), extractClientIp(servletReq));
        return new MessageResponse("If an account exists for that organization and email, password reset instructions have been issued.");
    }

    @PostMapping("/api/auth/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        authService.confirmPasswordReset(request.token(), request.newPassword());
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public void logoutTenant(Authentication authentication, HttpServletRequest servletReq, HttpServletResponse servletRes) {
        AuthenticatedPrincipal principal = TenantContext.requireTenantPrincipal();
        Instant expiresAt = (Instant) authentication.getCredentials();
        authService.revokeToken(principal, expiresAt, "USER_LOGOUT");
        clearRefreshCookie(servletReq, servletRes);
    }

    @PostMapping("/api/platform/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "')")
    public void logoutPlatform(Authentication authentication, HttpServletRequest servletReq, HttpServletResponse servletRes) {
        AuthenticatedPrincipal principal = TenantContext.requirePlatformPrincipal();
        Instant expiresAt = (Instant) authentication.getCredentials();
        authService.revokeToken(principal, expiresAt, "USER_LOGOUT");
        clearRefreshCookie(servletReq, servletRes);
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
                principal.roles(),
                authService.resolvePermissions(principal)
        );
    }

    private String readCookieRefreshToken(HttpServletRequest req) {
        if (req.getCookies() == null) {
            return null;
        }
        String clientHeader = req.getHeader("X-FlowNexus-Client");
        if (clientHeader == null || clientHeader.isBlank()) {
            throw new BadCredentialsException("CSRF protection header required for cookie refresh");
        }
        for (Cookie cookie : req.getCookies()) {
            if (REFRESH_COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void writeRefreshCookie(HttpServletRequest req, HttpServletResponse res, String refreshToken, Instant expiresAt) {
        if (refreshToken == null || expiresAt == null) {
            return;
        }
        long maxAge = Math.max(0L, Duration.between(Instant.now(), expiresAt).getSeconds());
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE_NAME, refreshToken)
                .httpOnly(true)
                .secure(req.isSecure())
                .sameSite("Strict")
                .path("/api/auth")
                .maxAge(maxAge)
                .build();
        res.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletRequest req, HttpServletResponse res) {
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(req.isSecure())
                .sameSite("Strict")
                .path("/api/auth")
                .maxAge(0)
                .build();
        res.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static String extractClientIp(HttpServletRequest req) {
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }

    public record IdentifyOrgRequest(@NotBlank String orgCode) {}

    public record TenantLoginRequest(@NotNull UUID tenantId, @NotBlank @Email String email, @NotBlank String password) {}

    public record PlatformLoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    public record RefreshRequest(String refreshToken) {}

    public record ForgotPasswordRequest(@NotBlank String orgCode, @NotBlank @Email String email) {}

    public record ResetPasswordRequest(@NotBlank String token, @NotBlank String newPassword) {}

    public record MessageResponse(String message) {}

    public record TenantMeResponse(
            UUID userId,
            UUID tenantId,
            UUID organizationId,
            String email,
            Set<String> roles,
            Set<String> permissions
    ) {}
}
