# FlowNexus — Product Owner Decisions Implementation Report

**Date:** 2026-12-07  
**Scope:** Implementation and verification of `PO-DEC-01`, `PO-DEC-02`, and `PO-DEC-03` across `apps/api`, `apps/web`, and Flyway migration `V16`.

---

## 1. Implemented Decisions

### `PO-DEC-01` — Tenant Login (`Organization Code → User ID + Password`)
- **Backend Login Contract (`AuthController`, `AuthService`, `TenantUserRepository`):**
  - Updated `POST /api/auth/login` (`TenantLoginRequest`) to accept `tenantId`, `userId`, and `password` instead of `email`.
  - `AuthService.loginTenant(...)` normalizes `userId` (`trim().toUpperCase(Locale.ROOT)`) and resolves the user strictly within the identified tenant via `TenantUserRepository.findByTenantIdAndUserCode(tenantId, userCode)`. Cross-tenant `userId`s are rejected with `401 Unauthorized`.
  - Email is no longer accepted as a tenant login identifier; email remains the contact, invitation, verification, and password-reset identity.
  - Platform Super Admin login (`POST /api/platform/auth/login`) remains `email + password`.
- **Database Migration (`V16__po_decisions_login_verification_core_gate.sql`):**
  - Added `UNIQUE (tenant_id, user_code)` constraint (`uq_tenant_users_tenant_user_code`) and index `idx_tenant_users_tenant_user_code` on `tenant_users`.
- **Frontend (`LoginPage.tsx`, `AuthContext.tsx`, `client.ts`):**
  - Updated the tenant credentials step (`CREDENTIALS` view) to prompt for **User ID** (`USR-XXXXXXXXXX`) and **Password** after organization identification (`IDENTIFY_ORG`), while preserving **Work Email** for the `FORGOT_PASSWORD` flow.

### `PO-DEC-02` — Mandatory Email Verification
- **Login, Refresh, and Active-Principal Enforcement (`AuthService`, `EmailVerificationRequiredException`, `GlobalExceptionHandler`):**
  - `AuthService.loginTenant(...)` verifies the BCrypt password first (preventing user-enumeration / verification-state leakage on wrong passwords) and then checks `user.isEmailVerified()`. Unverified users receive `403 Forbidden` (`error: "EMAIL_VERIFICATION_REQUIRED"`) with zero access tokens or refresh cookies issued.
  - `AuthService.refresh(...)` (`TENANT` scope) and `AuthService.isPrincipalActive(...)` (`TENANT` scope) also enforce `user.isEmailVerified()`.
- **Email Change Invalidation (`TenantUser.changeEmail`, `EmailVerificationService.changeEmailAndRequireVerification`):**
  - Changing a user's email revokes pending verification tokens, resets `emailVerified = false` and `emailVerifiedAt = null`, increments `tokenVersion` (immediately invalidating existing JWTs and blocking refresh), and dispatches a new verification token.
- **Data Hygiene (`V16`):**
  - `V16` does **not** silently mark existing unverified accounts as verified.
- **Frontend (`LoginPage.tsx`):**
  - Surfaces the `403` email verification error clearly and directs unverified users to `/verify-email` to complete or resend verification.

### `PO-DEC-03` — Core Configuration Gate
- **Persistence & Domain State (`OrganizationSettings`, `CoreConfigurationStatus`, `V16`):**
  - Added `core_config_status` (`NOT_STARTED`, `PENDING_APPROVAL`, `APPROVED`, `REJECTED`, `LEGACY_GRANDFATHERED`), the 5 boolean area flags (`org_structure_configured`, `employee_designation_configured`, `roles_configured`, `permissions_configured`, `access_scopes_configured`), `core_config_approved_by`, `core_config_approved_at`, and `core_config_rejection_reason` to `organization_settings`.
  - `V16` backfills `LEGACY_GRANDFATHERED` only for `ACTIVE` organizations that already have both `departments` and `tenant_users`. Empty or `PENDING_ACTIVATION` organizations remain `NOT_STARTED`.
- **API & Authorization (`OrganizationController`, `OrganizationStructureService`):**
  - Added `GET /api/organization/core-config` (`TENANT_ORG_ADMIN` or `TENANT_DEPT_MANAGER` read visibility) and `PUT /api/organization/core-config`, `POST /api/organization/core-config/submit`, `POST /api/organization/core-config/approve`, `POST /api/organization/core-config/reject` (strictly `TENANT_ORG_ADMIN` only).
  - Submission and approval require all 5 core configuration areas to be `true` (`409 Conflict` otherwise). All state transitions are recorded in `audit_events`.
  - Post-approval security-relevant changes (creating/archiving departments or teams in `OrganizationStructureService`, or creating custom roles via `RbacService` publishing `CoreSecurityConfigChangedEvent`) automatically invalidate `APPROVED` back to `PENDING_APPROVAL` and audit `CORE_CONFIG_APPROVAL_INVALIDATED`.
- **Invitation Gate (`InvitationService`):**
  - Both `invite(...)` and `resendInvitation(...)` enforce `settings.isInvitationsAllowed()` (`APPROVED` or `LEGACY_GRANDFATHERED`), returning `409 Conflict` when locked (after checking actor/role authorization so unauthorized callers still receive `403 Forbidden`).
- **Frontend (`OrgAdminDashboard.tsx`, `client.ts`):**
  - Added the **Core Organization Configuration Gate** card in the `Settings` tab (5-area checklist, status badge, submit/approve/reject actions) and an invitation-lock banner + disabled submit state in the `Employees` tab when `invitationsAllowed` is `false`.

---

## 2. Verification Results

| Check | Command | Result |
|---|---|---|
| **Backend Unit, ArchUnit & Integration Suite** | `mvn.cmd -B -o -f "apps\api\pom.xml" test` | **PASS** — 76 tests run, 0 failures, 0 errors (5 env-gated tests skipped: 4 live-PG/SMTP tests in default run, 1 live Brevo SMTP test). Includes `ModuleBoundaryTest` (3/3) and `ProductOwnerDecisionsTest` (3/3). |
| **Live PostgreSQL 16.14 Migration & Schema Validation** | `$env:FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY='true'; mvn.cmd -B -o -f "apps\api\pom.xml" -Dtest=PostgresV14AndV15SecurityMigrationTest test` | **PASS** — 1 test run, 0 failures, 0 errors. Verified `V16` fresh migration, `V13 → V16` upgrade backfill (`LEGACY_GRANDFATHERED` vs `NOT_STARTED`), and Hibernate `ddl-auto=validate` on PostgreSQL 16.14. |
| **Frontend TypeScript & Vite Production Build** | `npm.cmd --prefix "apps\web" run build` | **PASS** — `tsc && vite build` succeeded cleanly (52 modules transformed). |
