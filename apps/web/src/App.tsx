import React from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';
import { ProtectedRoute } from './components/ProtectedRoute';
import { ROLES, useAuth } from './context/AuthContext';
import { ActivateOrganizationPage } from './pages/ActivateOrganizationPage';
import { AcceptInvitationPage } from './pages/AcceptInvitationPage';
import { DeptManagerDashboard } from './pages/DeptManagerDashboard';
import { EmployeeDashboard } from './pages/EmployeeDashboard';
import { LoginPage } from './pages/LoginPage';
import { OrgAdminDashboard } from './pages/OrgAdminDashboard';
import { PlatformLoginPage } from './pages/PlatformLoginPage';
import { SuperAdminDashboard } from './pages/SuperAdminDashboard';
import { VerifyEmailPage } from './pages/VerifyEmailPage';

function RootRedirect() {
  const { isAuthenticated, homeRoute } = useAuth();
  return <Navigate to={isAuthenticated ? homeRoute : '/login'} replace />;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/reset-password" element={<LoginPage />} />
      <Route path="/activate-organization" element={<ActivateOrganizationPage />} />
      <Route path="/accept-invitation" element={<AcceptInvitationPage />} />
      <Route path="/verify-email" element={<VerifyEmailPage />} />
      <Route path="/platform-login" element={<PlatformLoginPage />} />

      <Route
        path="/platform/dashboard"
        element={
          <ProtectedRoute requiredScope="PLATFORM" requiredRole={ROLES.PLATFORM_SUPER_ADMIN}>
            <SuperAdminDashboard />
          </ProtectedRoute>
        }
      />

      <Route
        path="/dashboard/org-admin"
        element={
          <ProtectedRoute requiredScope="TENANT" requiredRole={ROLES.TENANT_ORG_ADMIN}>
            <OrgAdminDashboard />
          </ProtectedRoute>
        }
      />

      <Route
        path="/dashboard/dept-manager"
        element={
          <ProtectedRoute requiredScope="TENANT" requiredRole={ROLES.TENANT_DEPT_MANAGER}>
            <DeptManagerDashboard />
          </ProtectedRoute>
        }
      />

      <Route
        path="/dashboard/employee"
        element={
          <ProtectedRoute requiredScope="TENANT">
            <EmployeeDashboard />
          </ProtectedRoute>
        }
      />

      <Route path="/" element={<RootRedirect />} />
      <Route path="*" element={<RootRedirect />} />
    </Routes>
  );
}
