package com.flownexus.sharedkernel.security;

/**
 * Canonical role and scope constants enforcing strict separation between PLATFORM and TENANT scopes.
 */
public final class RoleConstants {

    private RoleConstants() {
    }

    public static final String SCOPE_PLATFORM = "SCOPE_PLATFORM";
    public static final String SCOPE_TENANT = "SCOPE_TENANT";

    // Platform roles (never valid for tenant endpoints)
    public static final String PLATFORM_SUPER_ADMIN = "ROLE_PLATFORM_SUPER_ADMIN";

    // Tenant roles (never valid for platform endpoints)
    public static final String TENANT_ORG_ADMIN = "ROLE_TENANT_ORG_ADMIN";
    public static final String TENANT_DEPT_MANAGER = "ROLE_TENANT_DEPT_MANAGER";
    public static final String TENANT_EMPLOYEE = "ROLE_TENANT_EMPLOYEE";
}
