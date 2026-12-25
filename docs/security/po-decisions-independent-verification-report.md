# FlowNexus — Independent Verification of PO Decisions Implementation (V16)

**Date:** 2026-12-07  
**Verifier Role:** Independent Security & Architecture Verification  
**Scope:** `PO-DEC-01`, `PO-DEC-02`, `PO-DEC-03`, Flyway `V16`, backend API/services, frontend `apps/web`, PostgreSQL 16.14 schema & upgrade verification.  
**Final Status:** **VERIFIED WITH ACCEPTED RISKS**

---

## 1. Files and Classes Inspected

- **Database Migrations:**
  - `apps/api/src/main/resources/db/migration/V16__po_decisions_login_verification_core_gate.sql`
  - `apps/api/src/main/resources/db/migration/V9__auth_rbac_lifecycle_hardening.sql`
- **Backend Identity & Authentication:**
  - `apps/api/src/main/java/com/flownexus/modules/identity/api/AuthController.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/api/EmailVerificationController.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/api/RbacController.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/application/AuthService.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/application/EmailVerificationService.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/application/RbacService.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/domain/TenantUser.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/domain/EmailVerificationToken.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/infrastructure/TenantUserRepository.java`
  - `apps/api/src/main/java/com/flownexus/sharedkernel/exception/EmailVerificationRequiredException.java`
  - `apps/api/src/main/java/com/flownexus/sharedkernel/exception/GlobalExceptionHandler.java`
  - `apps/api/src/main/java/com/flownexus/sharedkernel/security/CoreSecurityConfigChangedEvent.java`
- **Backend Organization & Invitations:**
  - `apps/api/src/main/java/com/flownexus/modules/organization/api/OrganizationController.java`
  - `apps/api/src/main/java/com/flownexus/modules/organization/api/EmployeeController.java`
  - `apps/api/src/main/java/com/flownexus/modules/organization/application/OrganizationStructureService.java`
  - `apps/api/src/main/java/com/flownexus/modules/organization/application/InvitationService.java`
  - `apps/api/src/main/java/com/flownexus/modules/organization/application/EmployeeLifecycleService.java`
  - `apps/api/src/main/java/com/flownexus/modules/organization/domain/OrganizationSettings.java`
  - `apps/api/src/main/java/com/flownexus/modules/organization/domain/CoreConfigurationStatus.java`
- **Frontend:**
  - `apps/web/src/pages/LoginPage.tsx`
  - `apps/web/src/pages/OrgAdminDashboard.tsx`
  - `apps/web/src/context/AuthContext.tsx`
  - `apps/web/src/api/client.ts`
- **Tests:**
  - `apps/api/src/test/java/com/flownexus/integration/ProductOwnerDecisionsTest.java`
  - `apps/api/src/test/java/com/flownexus/integration/PostgresV16PoDecisionsMigrationTest.java`
  - `apps/api/src/test/java/com/flownexus/integration/EmailVerificationIntegrationTest.java`

---

## 2. Actual Behavior Verified from Source

### `PO-DEC-01` — Tenant Login (`Organization Code → User ID + Password`)
- `AuthController.loginTenant` (`POST /api/auth/login`) accepts `TenantLoginRequest(@NotNull UUID tenantId, @NotBlank String userId, @NotBlank String password)`.
- `AuthService.loginTenant` normalizes `userId` (`trim().toUpperCase(Locale.ROOT)`) and queries `userRepository.findByTenantIdAndUserCode(tenantId, normalizedCode)` — strictly tenant-scoped.
- Passing an email address in `userId` or a `userCode` belonging to another tenant returns `401 Unauthorized` (`"Invalid credentials"`) with no disclosure of whether the user exists in another tenant.
- `AuthService.loginPlatform` (`POST /api/platform/auth/login`) remains independent (`email + password`).
- `V16` enforces `UNIQUE (tenant_id, user_code)` (`uq_tenant_users_tenant_user_code`) and indexes `(tenant_id, user_code)` in PostgreSQL.

### `PO-DEC-02` — Mandatory Email Verification
- `AuthService.loginTenant` checks `passwordEncoder.matches(...)` **before** checking `user.isEmailVerified()`. Wrong passwords return `401` (preventing verification-status enumeration); valid passwords on unverified accounts return `403 Forbidden` (`error: "EMAIL_VERIFICATION_REQUIRED"`) with zero JWTs and zero `fn_refresh` cookies.
- `AuthService.refresh` (`TENANT` scope) and `AuthService.isPrincipalActive` (`TENANT` scope) both enforce `user.isEmailVerified()`.
- `AuthService.confirmPasswordReset` updates `passwordHash` and bumps `tokenVersion` without calling `markEmailVerified`.
- `EmailVerificationService.verifyEmail` atomically consumes pending, non-expired tokens via `consumeIfPendingAndValid(tokenHash, now)`, rejecting `USED`, `REVOKED`, and `EXPIRED` tokens, and (after remediation) verifies `token.getNormalizedEmail()` matches `user.getNormalizedEmail()`.
- `EmailVerificationService.resendVerification` enforces `loginRateLimiter` and `resendCooldownSeconds`.
- `EmailVerificationService.changeEmailAndRequireVerification` revokes pending tokens, resets `emailVerified = false` and `emailVerifiedAt = null`, bumps `tokenVersion += 1`, and dispatches a new verification token.
- No other endpoint (`activate-organization`, `invitations/accept`, `reset-password`) issues tenant JWT or refresh credentials.

### `PO-DEC-03` — Core Configuration Gate
- **Approval Authority:** `GET /api/organization/core-config` allows `ROLE_TENANT_ORG_ADMIN` and `ROLE_TENANT_DEPT_MANAGER` (read-only visibility into lock status). `PUT /api/organization/core-config`, `POST /api/organization/core-config/submit`, `POST /api/organization/core-config/approve`, and `POST /api/organization/core-config/reject` are strictly restricted to `ROLE_TENANT_ORG_ADMIN`. Department Managers receive `403 Forbidden`.
- **Self-Approval Behavior (Policy Observation):** Currently, the same `ROLE_TENANT_ORG_ADMIN` who updates and submits Core Configuration can also call `/api/organization/core-config/approve`. `OrganizationSettings.coreConfigApprovedBy` and `coreConfigApprovedAt` record the actual approver UUID and timestamp, and `CORE_CONFIG_APPROVED` is audited, but four-eyes separation is **not** enforced. Per verification rules, this policy was not changed without Product Owner approval.
- **Approval Invalidation:** Creating or archiving a `Department` or `Team` in `OrganizationStructureService`, or creating a custom `Role` in `RbacService` (via synchronous `@EventListener` on `CoreSecurityConfigChangedEvent` inside the caller's transaction), atomically invalidates `APPROVED` → `PENDING_APPROVAL` and audits `CORE_CONFIG_APPROVAL_INVALIDATED`.
- **Legacy Grandfathering:** `V16` deterministically transitions `organization_settings.core_config_status` to `LEGACY_GRANDFATHERED` **only** where `core_config_status = 'NOT_STARTED'`, the organization is `ACTIVE`, and at least one `departments` row and one `tenant_users` row exist. `PENDING_ACTIVATION` or empty organizations remain `NOT_STARTED`. No tenant API can assign `LEGACY_GRANDFATHERED`.
- **Invitation Enforcement:** `InvitationService.invite` and `InvitationService.resendInvitation` check actor/role authorization first (so unauthorized callers receive `403 Forbidden` rather than learning Core Configuration state) and then enforce `settings.isInvitationsAllowed()` (`APPROVED` or `LEGACY_GRANDFATHERED`), returning `409 Conflict` when locked.

---

## 3. Findings Categorized by Severity

| Severity | Finding | Status |
|---|---|---|
| **HIGH** | **False-positive `orgStructureConfigured` checklist flag:** `OrganizationStructureService.updateCoreConfiguration` previously allowed an Org Admin to set `orgStructureConfigured = true` even when the organization had zero active departments. | **FIXED** (server now rejects `orgStructureConfigured = true` with `409 Conflict` if zero active `Department`s exist). |
| **MEDIUM** | **Concurrent email-change token mismatch risk:** `EmailVerificationService.verifyEmail` did not assert that `token.getNormalizedEmail()` still matches `user.getNormalizedEmail()`, creating a race window if an email change occurred concurrently with an older pending token. | **FIXED** (`verifyEmail` now rejects tokens whose `normalizedEmail` no longer matches `user.getNormalizedEmail()`). |
| **MEDIUM** | **Attestation-based flags for unmodeled/optional areas:** `employeeDesignationConfigured`, `rolesConfigured`, `permissionsConfigured`, and `accessScopesConfigured` are Admin-attested booleans because no `Designation` entity exists yet in the domain model and custom roles/scopes beyond seeded system defaults are optional. | **OPEN — ACCEPTED RISK** (requires future Designation/Configuration domain model in subsequent phases if hard structural validation is desired). |
| **MEDIUM** | **Self-approval permitted for Org Admin:** A single `ROLE_TENANT_ORG_ADMIN` can submit and approve their own Core Configuration. | **OPEN — PO POLICY DECISION** (documented; not altered without PO approval). |
| **LOW** | **Migration-time grandfathering audit row:** `V16` backfills `LEGACY_GRANDFATHERED` in SQL without inserting an `audit_events` row (no actor principal exists during Flyway migration). Provenance is recorded in `flyway_schema_history`. | **ACCEPTED** |

---

## 4. Confirmed Defects and Exact Fixes

1. **`EmailVerificationService.java` (lines 118–120):** Added check `if (!user.getNormalizedEmail().equalsIgnoreCase(token.getNormalizedEmail())) throw new IllegalStateException("Verification link no longer matches the current account email");` inside `verifyEmail(...)`.
2. **`OrganizationStructureService.java` (lines 207–212):** Added server-side validation in `updateCoreConfiguration(...)` requiring at least one `ACTIVE` `Department` in `departmentRepository` before `orgStructureConfigured` can be set to `true`.
3. **`PostgresV16PoDecisionsMigrationTest.java`:** Created a dedicated PostgreSQL 16.14 `V16` verification test covering fresh `V1–V16`, `V13→V16` upgrade backfill (`ACTIVE` populated vs. `ACTIVE` empty vs. `PENDING_ACTIVATION`), `uq_tenant_users_tenant_user_code`, `chk_org_settings_core_config_status`, and Hibernate `ddl-auto=validate`.

---

## 5. PostgreSQL V16 Migration Evidence

- **Command:**
  ```powershell
  $env:FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY='true'; mvn.cmd -B -o -f "apps\api\pom.xml" -Dtest=PostgresV16PoDecisionsMigrationTest test
  ```
- **Target:** PostgreSQL 16.14 (`jdbc:postgresql://localhost:5432/flownexus`)
- **Result:** `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0` (`BUILD SUCCESS`)
- **Verified:**
  - Fresh `V1–V16` migration in schema `verify_v16_po` + Hibernate `ddl-auto=validate`.
  - `uq_tenant_users_tenant_user_code` rejects duplicate `(tenant_id, user_code)`.
  - `chk_org_settings_core_config_status` rejects invalid status strings.
  - `V13 → V16` upgrade in schema `verify_upgrade_v16_po`: `ACTIVE` org with departments + users → `LEGACY_GRANDFATHERED`; `ACTIVE` org with departments but no users → `NOT_STARTED`; `PENDING_ACTIVATION` org with departments + users → `NOT_STARTED`.

---

## 6. Backend Test Results

- **Command:**
  ```powershell
  mvn.cmd -B -o -f "apps\api\pom.xml" test
  ```
- **Result:** `Tests run: 77, Failures: 0, Errors: 0, Skipped: 6` (`BUILD SUCCESS`)
- **Key Suites Executed & Passed:**
  - `ModuleBoundaryTest` (`3/3`)
  - `ProductOwnerDecisionsTest` (`3/3` — covers `PO-DEC-01` tenant-scoped `userId` login, email-as-login rejection, cross-tenant `userId` rejection; `PO-DEC-02` unverified login `403`, password-reset preserving unverified state, revoked/replayed verification tokens, email-change JWT & refresh invalidation; `PO-DEC-03` false-positive `orgStructureConfigured` rejection, Dept Manager `403`, incomplete checklist `409`, submit/reject/self-approve lifecycle, post-approval invalidation on custom role creation, invitation/resend `409` enforcement)
  - `EmailVerificationIntegrationTest`, `Phase1`–`Phase10`, `SecurityAndAuthorizationRemediationTest`

---

## 7. Frontend Build Results

- **Command:**
  ```powershell
  npm.cmd --prefix "apps\web" run build
  ```
- **Result:** **PASS** (`tsc && vite build`, 52 modules transformed, exit code `0`).

---

## 8. Tests Skipped and Exact Reasons

During the default `mvn test` run (`77` run, `6` skipped):
- `BrevoLiveSmtpDeliveryTest` (`1` skipped): gated by live Brevo SMTP environment credentials.
- `PostgresConcurrentTaskClaimTest`, `PostgresV12MigrationVerificationTest`, `PostgresV14AndV15SecurityMigrationTest`, `PostgresV16PoDecisionsMigrationTest`, `RealSmtpPasswordResetVerificationTest` (`5` env-gated tests skipped when `FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY` / live SMTP env vars are not set; `PostgresV16PoDecisionsMigrationTest` was executed explicitly with `FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY=true` and passed `1/1`).

---

## 9. Remaining Risks and Unresolved Product Owner Decisions

1. **Self-Approval Policy (`PO-DEC-03`):** Should a single `ROLE_TENANT_ORG_ADMIN` be permitted to both submit and approve Core Organization Configuration, or should a second Org Admin / Platform Super Admin approval be required?
2. **Designation / Structure Domain Model (`PO-DEC-03`):** Currently `employeeDesignationConfigured`, `rolesConfigured`, `permissionsConfigured`, and `accessScopesConfigured` are Admin attestations rather than hard-validated against a dedicated Designation entity. Product Owner / LLD-02 should confirm whether Designation entities are needed before hard validation is added.

---

## 10. Final Status

**VERIFIED WITH ACCEPTED RISKS**
