package com.flownexus.sharedkernel.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

/**
 * Server-derived tenant and platform context accessor.
 * Never reads tenant_id from client request headers, query params, or bodies.
 */
public final class TenantContext {

    private TenantContext() {
    }

    public static AuthenticatedPrincipal requirePrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedPrincipal principal)) {
            throw new AccessDeniedException("Authentication required");
        }
        return principal;
    }

    public static AuthenticatedPrincipal requireTenantPrincipal() {
        AuthenticatedPrincipal principal = requirePrincipal();
        if (!principal.isTenant()) {
            throw new AccessDeniedException("Tenant-scoped authentication required");
        }
        return principal;
    }

    public static UUID requireTenantId() {
        return requireTenantPrincipal().tenantId();
    }

    public static AuthenticatedPrincipal requirePlatformPrincipal() {
        AuthenticatedPrincipal principal = requirePrincipal();
        if (!principal.isPlatform()) {
            throw new AccessDeniedException("Platform-scoped authentication required");
        }
        return principal;
    }
}
