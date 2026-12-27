package com.flownexus.modules.identity.api;

import com.flownexus.modules.identity.application.AuthService;
import com.flownexus.modules.platform.application.PlatformOrganizationService;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.PrincipalScope;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@RestController
public class AuthController {

    private static final String REFRESH_COOKIE_NAME = "fn_refresh";
    private static final String PLATFORM_REFRESH_COOKIE_NAME = "fn_platform_refresh";

    private final AuthService authService;
    private final PlatformOrganizationService platformOrganizationService;
    private final Set<String> allowedFrontendOrigins;
    private final String refreshCookieSameSite;

    public AuthController(
            AuthService authService,
            PlatformOrganizationService platformOrganizationService,
            @Value("${flownexus.frontend.allowed-origins:${flownexus.frontend.base-url:http://localhost:5173}}") String allowedOriginsCsv,
            @Value("${flownexus.security.refresh-cookie-same-site:Strict}") String refreshCookieSameSite
    ) {
        this.authService = authService;
        this.platformOrganizationService = platformOrganizationService;
        this.refreshCookieSameSite = refreshCookieSameSite;
        this.allowedFrontendOrigins = java.util.Arrays.stream(allowedOriginsCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(AuthController::normalizeOrigin)
                .map(String::toLowerCase)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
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
                request.tenantId(), request.userId(), request.password(), extractClientIp(servletReq)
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
        writeRefreshCookie(servletReq, servletRes, PLATFORM_REFRESH_COOKIE_NAME, "/api/platform/auth",
                result.refreshToken(), result.refreshExpiresAt());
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
                : readCookieRefreshToken(servletReq, REFRESH_COOKIE_NAME);

        if (tokenToUse == null || tokenToUse.isBlank()) {
            throw new BadCredentialsException("Missing refresh token");
        }
        AuthService.LoginResult result = authService.refresh(tokenToUse, PrincipalScope.TENANT);
        writeRefreshCookie(servletReq, servletRes, REFRESH_COOKIE_NAME, "/api/auth",
                result.refreshToken(), result.refreshExpiresAt());
        return result;
    }

    @PostMapping("/api/platform/auth/refresh")
    public AuthService.LoginResult refreshPlatform(
            @RequestBody(required = false) RefreshRequest request,
            HttpServletRequest servletReq,
            HttpServletResponse servletRes
    ) {
        String bodyToken = request == null ? null : request.refreshToken();
        String tokenToUse = (bodyToken != null && !bodyToken.isBlank())
                ? bodyToken.trim()
                : readCookieRefreshToken(servletReq, PLATFORM_REFRESH_COOKIE_NAME);

        if (tokenToUse == null || tokenToUse.isBlank()) {
            throw new BadCredentialsException("Missing platform refresh token");
        }
        AuthService.LoginResult result = authService.refresh(tokenToUse, PrincipalScope.PLATFORM);
        writeRefreshCookie(servletReq, servletRes, PLATFORM_REFRESH_COOKIE_NAME, "/api/platform/auth",
                result.refreshToken(), result.refreshExpiresAt());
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

    @GetMapping("/api/auth/activate-organization/validate")
    public PlatformOrganizationService.ActivationTokenValidationResult validateOrganizationActivation(
            @RequestParam String token,
            HttpServletRequest servletReq
    ) {
        return platformOrganizationService.validateActivationToken(token, extractClientIp(servletReq));
    }

    @PostMapping("/api/auth/activate-organization")
    public PlatformOrganizationService.CompletedOrganizationActivationResult completeOrganizationActivation(
            @Valid @RequestBody CompleteOrganizationActivationRequest request,
            HttpServletRequest servletReq
    ) {
        return platformOrganizationService.completeOrganizationActivation(
                request.token(),
                request.password(),
                extractClientIp(servletReq)
        );
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public void logoutTenant(Authentication authentication, HttpServletRequest servletReq, HttpServletResponse servletRes) {
        AuthenticatedPrincipal principal = TenantContext.requireTenantPrincipal();
        Instant expiresAt = (Instant) authentication.getCredentials();
        authService.revokeToken(principal, expiresAt, "USER_LOGOUT");
        clearRefreshCookie(servletReq, servletRes, REFRESH_COOKIE_NAME, "/api/auth");
    }

    @PostMapping("/api/auth/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public void logoutAllTenant(Authentication authentication, HttpServletRequest servletReq, HttpServletResponse servletRes) {
        AuthenticatedPrincipal principal = TenantContext.requireTenantPrincipal();
        Instant expiresAt = (Instant) authentication.getCredentials();
        authService.logoutAll(principal, expiresAt, "USER_LOGOUT_ALL");
        clearRefreshCookie(servletReq, servletRes, REFRESH_COOKIE_NAME, "/api/auth");
    }

    @PostMapping("/api/platform/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "')")
    public void logoutPlatform(Authentication authentication, HttpServletRequest servletReq, HttpServletResponse servletRes) {
        AuthenticatedPrincipal principal = TenantContext.requirePlatformPrincipal();
        Instant expiresAt = (Instant) authentication.getCredentials();
        authService.revokeToken(principal, expiresAt, "USER_LOGOUT");
        clearRefreshCookie(servletReq, servletRes, PLATFORM_REFRESH_COOKIE_NAME, "/api/platform/auth");
    }

    @PostMapping("/api/platform/auth/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "')")
    public void logoutAllPlatform(Authentication authentication, HttpServletRequest servletReq, HttpServletResponse servletRes) {
        AuthenticatedPrincipal principal = TenantContext.requirePlatformPrincipal();
        Instant expiresAt = (Instant) authentication.getCredentials();
        authService.logoutAll(principal, expiresAt, "USER_LOGOUT_ALL");
        clearRefreshCookie(servletReq, servletRes, PLATFORM_REFRESH_COOKIE_NAME, "/api/platform/auth");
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

    private String readCookieRefreshToken(HttpServletRequest req, String cookieName) {
        if (req.getCookies() == null) {
            return null;
        }
        String clientHeader = req.getHeader("X-FlowNexus-Client");
        if (clientHeader == null || clientHeader.isBlank()) {
            throw new BadCredentialsException("CSRF protection header required for cookie refresh");
        }
        validateOriginIfPresent(req);
        for (Cookie cookie : req.getCookies()) {
            if (cookieName.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void validateOriginIfPresent(HttpServletRequest req) {
        String origin = req.getHeader("Origin");
        if (origin != null && !origin.isBlank()) {
            if (!allowedFrontendOrigins.contains(normalizeOrigin(origin).toLowerCase())) {
                throw new BadCredentialsException("Untrusted request Origin");
            }
            return;
        }
        String referer = req.getHeader("Referer");
        if (referer != null && !referer.isBlank() && !allowedFrontendOrigins.contains(normalizeOrigin(referer).toLowerCase())) {
            throw new BadCredentialsException("Untrusted request Referer");
        }
    }

    private static String normalizeOrigin(String raw) {
        try {
            URI uri = URI.create(raw.trim());
            int port = uri.getPort();
            return uri.getScheme() + "://" + uri.getHost() + (port > 0 ? ":" + port : "");
        } catch (IllegalArgumentException e) {
            return raw.trim();
        }
    }

    private void writeRefreshCookie(HttpServletRequest req, HttpServletResponse res, String refreshToken, Instant expiresAt) {
        writeRefreshCookie(req, res, REFRESH_COOKIE_NAME, "/api/auth", refreshToken, expiresAt);
    }

    private void writeRefreshCookie(HttpServletRequest req, HttpServletResponse res, String cookieName, String path, String refreshToken, Instant expiresAt) {
        if (refreshToken == null || expiresAt == null) {
            return;
        }
        long maxAge = Math.max(0L, Duration.between(Instant.now(), expiresAt).getSeconds());
        boolean secure = req.isSecure() || "None".equalsIgnoreCase(refreshCookieSameSite);
        ResponseCookie cookie = ResponseCookie.from(cookieName, refreshToken)
                .httpOnly(true)
                .secure(secure)
                .sameSite(refreshCookieSameSite)
                .path(path)
                .maxAge(maxAge)
                .build();
        res.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletRequest req, HttpServletResponse res, String cookieName, String path) {
        boolean secure = req.isSecure() || "None".equalsIgnoreCase(refreshCookieSameSite);
        ResponseCookie cookie = ResponseCookie.from(cookieName, "")
                .httpOnly(true)
                .secure(secure)
                .sameSite(refreshCookieSameSite)
                .path(path)
                .maxAge(0)
                .build();
        res.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static String extractClientIp(HttpServletRequest req) {
        return req.getRemoteAddr();
    }

    public record IdentifyOrgRequest(@NotBlank String orgCode) {}

    public record TenantLoginRequest(@NotNull UUID tenantId, @NotBlank String userId, @NotBlank String password) {}

    public record PlatformLoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    public record RefreshRequest(String refreshToken) {}

    public record ForgotPasswordRequest(@NotBlank String orgCode, @NotBlank @Email String email) {}

    public record ResetPasswordRequest(@NotBlank String token, @NotBlank String newPassword) {}

    public record CompleteOrganizationActivationRequest(
            @NotBlank String token,
            @Size(max = 128) String password
    ) {}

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
