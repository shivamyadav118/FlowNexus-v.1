import React from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { PrincipalScope } from '../api/client';
import { useAuth } from '../context/AuthContext';

interface ProtectedRouteProps {
  requiredScope: PrincipalScope;
  requiredRole?: string;
  children: React.ReactElement;
}

/**
 * Guards a route by authentication state, principal scope, and optional role authority.
 * Redirects unauthenticated users to /login and unauthorized roles to their own home dashboard.
 */
export function ProtectedRoute({ requiredScope, requiredRole, children }: ProtectedRouteProps) {
  const { isAuthenticated, initializing, hasAccess, homeRoute } = useAuth();
  const location = useLocation();

  if (initializing) {
    return null;
  }

  if (!isAuthenticated) {
    const loginPath = requiredScope === 'PLATFORM' ? '/platform/login' : '/login';
    return <Navigate to={loginPath} replace state={{ from: location }} />;
  }

  if (!hasAccess(requiredScope, requiredRole)) {
    return <Navigate to={homeRoute} replace />;
  }

  return children;
}
