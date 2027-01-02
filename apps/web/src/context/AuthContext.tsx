import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import {
  fetchTenantMe,
  loginPlatform as apiLoginPlatform,
  loginTenant as apiLoginTenant,
  logoutPlatform as apiLogoutPlatform,
  logoutTenant as apiLogoutTenant,
  PrincipalScope,
  refreshAuthToken,
  refreshPlatformAuthToken,
  setRefreshSessionHandler,
  setUnauthorizedHandler,
} from '../api/client';

const SESSION_HINT_KEY = 'fn_session_hint';
function readSessionHint(): 'platform' | 'tenant' | null {
  try {
    const v = window.sessionStorage.getItem(SESSION_HINT_KEY);
    return v === 'platform' || v === 'tenant' ? v : null;
  } catch {
    return null;
  }
}
function writeSessionHint(scope: 'platform' | 'tenant' | null): void {
  try {
    if (scope) window.sessionStorage.setItem(SESSION_HINT_KEY, scope);
    else window.sessionStorage.removeItem(SESSION_HINT_KEY);
  } catch {
    // Ignore storage restriction errors
  }
}

export const ROLES = {
  PLATFORM_SUPER_ADMIN: 'ROLE_PLATFORM_SUPER_ADMIN',
  TENANT_ORG_ADMIN: 'ROLE_TENANT_ORG_ADMIN',
  TENANT_DEPT_MANAGER: 'ROLE_TENANT_DEPT_MANAGER',
  TENANT_EMPLOYEE: 'ROLE_TENANT_EMPLOYEE',
} as const;

export interface AuthSession {
  accessToken: string;
  expiresAt: string;
  scope: PrincipalScope;
  tenantId: string | null;
  organizationId: string | null;
  email: string;
  roles: string[];
  permissions: string[];
}

interface AuthContextValue {
  session: AuthSession | null;
  isAuthenticated: boolean;
  initializing: boolean;
  homeRoute: string;
  loginTenant: (tenantId: string, userId: string, password: string) => Promise<string>;
  loginPlatform: (email: string, password: string) => Promise<string>;
  refreshSession: () => Promise<string | null>;
  logout: () => Promise<void>;
  hasAccess: (requiredScope: PrincipalScope, requiredRole?: string) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

/** Resolves the authorized dashboard route for a given scope and role list. */
export function resolveHomeRoute(scope: PrincipalScope, roles: string[]): string {
  if (scope === 'PLATFORM' && roles.includes(ROLES.PLATFORM_SUPER_ADMIN)) {
    return '/platform/dashboard';
  }
  if (scope === 'TENANT') {
    if (roles.includes(ROLES.TENANT_ORG_ADMIN)) {
      return '/dashboard/org-admin';
    }
    if (roles.includes(ROLES.TENANT_DEPT_MANAGER)) {
      return '/dashboard/dept-manager';
    }
    return '/dashboard/employee';
  }
  return '/login';
}

function isTokenExpired(expiresAt: string | null | undefined): boolean {
  if (!expiresAt) {
    return true;
  }
  const expiryMs = new Date(expiresAt).getTime();
  return Number.isNaN(expiryMs) || expiryMs <= Date.now();
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  // Access tokens remain strictly in-memory; refresh tokens live in HttpOnly cookies.
  const [session, setSession] = useState<AuthSession | null>(null);
  const [initializing, setInitializing] = useState(true);
  const refreshInFlightRef = React.useRef<Promise<string | null> | null>(null);

  const clearSession = useCallback(() => {
    writeSessionHint(null);
    setSession(null);
  }, []);

  const refreshSession = useCallback(async (): Promise<string | null> => {
    if (refreshInFlightRef.current) {
      return refreshInFlightRef.current;
    }
    const isPlatformPath = window.location.pathname.startsWith('/platform');
    const hint = readSessionHint();
    const usePlatform = hint === 'platform' || (hint === null && isPlatformPath);
    const promise = (async () => {
      try {
        const res = usePlatform ? await refreshPlatformAuthToken() : await refreshAuthToken();
        const token = res.accessToken ?? res.token ?? '';
        if (!token) {
          clearSession();
          return null;
        }
        let organizationId: string | null = null;
        let resolvedEmail = '';
        let resolvedRoles = res.roles;
        let resolvedPermissions: string[] = [];

        if (res.scope === 'TENANT') {
          try {
            const me = await fetchTenantMe(token);
            organizationId = me.organizationId;
            resolvedEmail = me.email;
            resolvedRoles = me.roles;
            resolvedPermissions = me.permissions ?? [];
          } catch {
            // Ignore optional profile enrichment failure
          }
        }

        writeSessionHint(res.scope === 'PLATFORM' ? 'platform' : 'tenant');
        setSession((prev) => ({
          accessToken: token,
          expiresAt: res.expiresAt,
          scope: res.scope,
          tenantId: res.tenantId,
          organizationId: organizationId ?? prev?.organizationId ?? null,
          email: resolvedEmail || prev?.email || '',
          roles: resolvedRoles,
          permissions: resolvedPermissions.length > 0 ? resolvedPermissions : prev?.permissions ?? [],
        }));
        return token;
      } catch {
        clearSession();
        return null;
      } finally {
        refreshInFlightRef.current = null;
      }
    })();
    refreshInFlightRef.current = promise;
    return promise;
  }, [clearSession]);

  useEffect(() => {
    setUnauthorizedHandler(clearSession);
    setRefreshSessionHandler(refreshSession);
    return () => {
      setUnauthorizedHandler(null);
      setRefreshSessionHandler(null);
    };
  }, [clearSession, refreshSession]);

  useEffect(() => {
    let active = true;
    const hint = readSessionHint();
    const onPublicRoute =
      window.location.pathname === '/login' ||
      window.location.pathname === '/reset-password' ||
      window.location.pathname === '/platform-login' ||
      window.location.pathname === '/activate-organization' ||
      window.location.pathname === '/accept-invitation' ||
      window.location.pathname === '/verify-email';
    if (!hint && onPublicRoute) {
      setInitializing(false);
      return;
    }
    void refreshSession().finally(() => {
      if (active) {
        setInitializing(false);
      }
    });
    return () => {
      active = false;
    };
  }, [refreshSession]);

  const loginTenant = useCallback(
    async (tenantId: string, userId: string, password: string): Promise<string> => {
      const res = await apiLoginTenant(tenantId.trim(), userId.trim(), password);
      const token = res.accessToken ?? res.token ?? '';
      if (!token) {
        throw new Error('Authentication response did not include an access token');
      }

      let organizationId: string | null = null;
      let resolvedEmail = userId.trim();
      let resolvedRoles = res.roles;
      let resolvedPermissions: string[] = [];
      try {
        const me = await fetchTenantMe(token);
        organizationId = me.organizationId;
        resolvedEmail = me.email;
        resolvedRoles = me.roles;
        resolvedPermissions = me.permissions ?? [];
      } catch {
        // Fallback to login payload if /api/tenant/me is unavailable
      }

      const nextSession: AuthSession = {
        accessToken: token,
        expiresAt: res.expiresAt,
        scope: res.scope,
        tenantId: res.tenantId,
        organizationId,
        email: resolvedEmail,
        roles: resolvedRoles,
        permissions: resolvedPermissions,
      };
      writeSessionHint('tenant');
      setSession(nextSession);
      return resolveHomeRoute(nextSession.scope, nextSession.roles);
    },
    []
  );

  const loginPlatform = useCallback(async (email: string, password: string): Promise<string> => {
    const res = await apiLoginPlatform(email.trim(), password);
    const token = res.accessToken ?? res.token ?? '';
    if (!token) {
      throw new Error('Authentication response did not include an access token');
    }

    const nextSession: AuthSession = {
      accessToken: token,
      expiresAt: res.expiresAt,
      scope: res.scope,
      tenantId: null,
      organizationId: null,
      email: email.trim(),
      roles: res.roles,
      permissions: [],
    };
    writeSessionHint('platform');
    setSession(nextSession);
    return resolveHomeRoute(nextSession.scope, nextSession.roles);
  }, []);

  const logout = useCallback(async () => {
    if (session?.accessToken) {
      try {
        if (session.scope === 'PLATFORM') {
          await apiLogoutPlatform(session.accessToken);
        } else {
          await apiLogoutTenant(session.accessToken);
        }
      } catch {
        // Always clear client session even if token was already expired/revoked
      }
    }
    clearSession();
  }, [session, clearSession]);

  const hasAccess = useCallback(
    (requiredScope: PrincipalScope, requiredRole?: string): boolean => {
      if (!session || isTokenExpired(session.expiresAt)) {
        return false;
      }
      if (session.scope !== requiredScope) {
        return false;
      }
      if (requiredRole && !session.roles.includes(requiredRole)) {
        return false;
      }
      return true;
    },
    [session]
  );

  const value = useMemo<AuthContextValue>(() => {
    const isAuthenticated = Boolean(session && !isTokenExpired(session.expiresAt));
    const homeRoute = session ? resolveHomeRoute(session.scope, session.roles) : '/login';
    return {
      session: isAuthenticated ? session : null,
      isAuthenticated,
      initializing,
      homeRoute,
      loginTenant,
      loginPlatform,
      refreshSession,
      logout,
      hasAccess,
    };
  }, [session, initializing, loginTenant, loginPlatform, refreshSession, logout, hasAccess]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return ctx;
}
