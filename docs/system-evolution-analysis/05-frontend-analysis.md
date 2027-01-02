# 05 — Frontend Analysis

## 1. Architecture & Routing
- **Stack:** React `18.3.1`, TypeScript `5.6.2`, Vite `5.4.10`, `react-router-dom 7.18.7`.
- **Auth Context (`src/context/AuthContext.tsx`):** Separates `PLATFORM` vs `TENANT` sessions, handles token refresh, and enforces `ProtectedRoute.tsx`.
- **API Client (`src/api/client.ts`):** Centralized typed `fetch` wrapper (`2,100+` lines) covering all 16 backend modules.

## 2. Pages & Components Inventory
- **Public / Auth Pages:** `LoginPage.tsx`, `PlatformLoginPage.tsx`, `ActivateOrganizationPage.tsx` (direct admin password creation form), `AcceptInvitationPage.tsx`, `VerifyEmailPage.tsx`.
- **Role Dashboards:** `SuperAdminDashboard.tsx`, `OrgAdminDashboard.tsx`, `DeptManagerDashboard.tsx`, `EmployeeDashboard.tsx`.
- **Modular Panels (`src/components/`):** `StructureCatalogPanel.tsx`, `DepartmentPortalPanel.tsx`, `DesignationManagementPanel.tsx`, `EmployeeDesignationPanel.tsx`, `EmployeePortalModal.tsx`, `EmployeeTransferModal.tsx`, `RbacManagementPanel.tsx`, `WorkflowDesignerPanel.tsx`, `AiConfiguratorPanel.tsx`, `DynamicDashboardPanel.tsx`, `ManufacturingPanel.tsx`, `ReportingPanel.tsx`.
- **Limitations:** Navigation is still primarily role-tab driven (`ORG_ADMIN_NAV`, `EmployeeDashboard` `navItems`) rather than dynamically assembled from a backend Capability/Workspace Registry.
