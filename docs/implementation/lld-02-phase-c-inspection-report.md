# FlowNexus — LLD-02 Phase C Final Source Inspection Report

- **Phase:** LLD-02 Phase C — Invitation & Employee Lifecycle Designation Integration
- **Baseline:** [LLD-02-designation-management.md](file:///E:/Nexora%20v.1/docs/architecture/organization-discovery/LLD-02-designation-management.md) (Version `1.5`)
- **Date:** 2026-12-07
- **Verdict:** **`PASS WITH ISSUES`** (no blocking correctness, security, or lock-order defects; 2 minor hardening items noted)
- **Phase D Readiness:** **Ready** — Phase C is safe to accept and Phase D can begin.

---

## 1. Source Files & Methods Inspected

- **Application Services**
  - [InvitationService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/organization/application/InvitationService.java): `invite`, `acceptInvitation`, `resendInvitation`
  - [EmployeeLifecycleService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/organization/application/EmployeeLifecycleService.java): `deactivate`, `createReactivationChallenge`, `reactivate`
- **API Controller & DTOs**
  - [EmployeeController.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/organization/api/EmployeeController.java): `InviteRequest`, `ReactivateRequest`, `EmployeeResponse`, `InvitationResponse`
- **Tests**
  - [PhaseCInvitationAndLifecycleDesignationTest.java](file:///E:/Nexora%20v.1/apps/api/src/test/java/com/flownexus/integration/PhaseCInvitationAndLifecycleDesignationTest.java)
  - [PostgresPhaseCConcurrencyTest.java](file:///E:/Nexora%20v.1/apps/api/src/test/java/com/flownexus/integration/PostgresPhaseCConcurrencyTest.java)

---

## 2. Confirmed Invariants

- **Tenant Isolation & Identity:** `EmployeeController` derives `tenantId` exclusively from `TenantContext.requireTenantPrincipal()`; request DTOs do not override tenant identity or privileged fields.
- **Invitation Creation (`InvitationService.invite`):**
  - Enforces department existence, `ORG_EMPLOYEE_MANAGE` / `DEPT_EMPLOYEE_MANAGE`, team-in-department validation, valid tenant role, and non-privileged role restrictions for non-org-admins.
  - Acquires `OrganizationSettings` lock (`findByTenantIdForUpdate`) before validating `isInvitationsAllowed()`, `isDesignationEnabled()` (when `designationId != null`), and locking `Designation` (`findByTenantIdAndIdForUpdate`) + checking `designation.isActive()`.
- **Invitation Acceptance (`InvitationService.acceptInvitation`):**
  - Follows the global lock order `OrganizationSettings → Designation → Invitation → TenantUser` (creates `TenantUser` after locking `OrganizationSettings`, `Designation`, and `Invitation` via `findByTokenHashForUpdate`).
  - Revalidates `invitation.isPendingAndValid(now)` and `Objects.equals(observedDesignationId, invitation.getDesignationId())` after acquiring locks.
  - Rejects acceptance (`409` via `IllegalStateException`) if `observedDesignationId != null` and either `designation_enabled == false` or the designation is archived.
  - Records `EmployeeDesignationHistory` with `changedBy = userId` (the invited user's newly created ID) and audits `EMPLOYEE_DESIGNATION_ASSIGNED` + `INVITATION_ACCEPTED`.
- **Employee Reactivation (`EmployeeLifecycleService.reactivate`):**
  - Enforces deactivated status, `enforceScope`, and `challengeToken` or `verifiedIdentity` (Org Admin only).
  - Computes `targetDesigId = clearDesignation ? null : (designationId != null ? designationId : observedDesigId)`.
  - Locks `OrganizationSettings` (`findByTenantIdForUpdate`) when `designationId != null` and requires `isDesignationEnabled()`; allows explicit `clearDesignation = true` even when `designation_enabled == false`.
  - Locks `observedDesigId` and `targetDesigId` in ascending UUID order (`TreeSet<UUID>`), verifies `targetDesignation.isActive()`, then locks `TenantUser` (`lockEmployeeForDesignationUpdate`) and revalidates `observedDesigId` and `!lockedSnapshot.active()`.
  - Updates `EmployeeDesignationHistory` (`computeEffectiveNow`) and `TenantUser.designationId` only when changed, and restores only explicit `validatedRoles`.
- **PostgreSQL Concurrency & Suite Verification:**
  - `mvn.cmd -B -o -f "apps\api\pom.xml" test`: `Tests run: 86, Failures: 0, Errors: 0, Skipped: 9` (`BUILD SUCCESS`).
  - `PostgresPhaseCConcurrencyTest,PostgresPhaseBConcurrencyAndConstraintsTest,PostgresV17AndV18DesignationMigrationTest`: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0` (`BUILD SUCCESS`).
  - `PostgresPhaseCConcurrencyTest` runs 2 concurrent threads (`Executors.newFixedThreadPool(2)` + `CountDownLatch`) against PostgreSQL 16.14 and verifies `successes == 1`, `conflicts == 1`, and final persisted `Designation`, `Invitation`, `TenantUser`, and `EmployeeDesignationHistory` consistency.

---

## 3. Findings by Severity

- **Minor — `InvitationService.resendInvitation` does not re-lock the existing `Invitation` row `FOR UPDATE`:**
  - In [InvitationService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/organization/application/InvitationService.java#L273-L307), `existing` is loaded via `invitationRepository.findById(invitationId)` before locking `OrganizationSettings` and `Designation`, and `existing.cancel(now)` is called without re-acquiring a pessimistic lock on `existing` or revalidating `existing.getStatus()` / `existing.getDesignationId()` post-lock. Under a concurrent `acceptInvitation` + `resendInvitation` race, an optimistic/lost-update race on `existing` is possible if no version column guards it.
- **Minor — `InvitationService.acceptInvitation` unconditionally locks `OrganizationSettings`:**
  - `settingsRepository.findByTenantIdForUpdate(tenantId)` is acquired even when `observedDesignationId == null`. While safe and compliant with the global lock order (`OrganizationSettings` first), it unnecessarily serializes designation-less invitation acceptances against settings updates.

---

## 4. Test Coverage Gaps

- **Expired-invitation rejection with designation:** `PhaseCInvitationAndLifecycleDesignationTest` does not explicitly assert expired-invitation rejection (covered earlier in `Phase2OrganizationAndInvitationTest` without designation).
- **Concurrent `resendInvitation` vs `acceptInvitation` / `archiveDesignation`:** `PostgresPhaseCConcurrencyTest` tests concurrent `archiveDesignation` vs `invite`/`acceptInvitation` and `reactivate`; concurrent `resendInvitation` races are not explicitly tested under PostgreSQL.

---

## 5. Exact Fixes Required (Optional Hardening, Non-Blocking)

1. In `InvitationService.resendInvitation`: after locking `OrganizationSettings` and `Designation`, lock the `Invitation` row (`FOR UPDATE` by ID/tenant) and revalidate `existing.getStatus() == InvitationStatus.PENDING` and `Objects.equals(designationId, existing.getDesignationId())` before calling `existing.cancel(now)`.
2. Optionally skip `settingsRepository.findByTenantIdForUpdate(tenantId)` in `acceptInvitation` when `observedDesignationId == null`.
