# FlowNexus — Phase 3: Implementation Gap Remediation Report

**Date:** `2026-12-30`

## Remediations Implemented

1. **REM-01 (P1 Security — Stale Authorization Snapshot in Async Export Worker):**
   - **Gap:** `ReportExportWorker.executeSingleJob` previously used `job.getRequesterRoles()` captured at job creation time. If a user was deactivated or had roles revoked before the worker claimed the job, the job could execute with stale privileges.
   - **Root Cause:** No live user/role re-validation inside `ReportExportWorker.executeSingleJob`.
   - **Fix:** Added `IdentityUserService.findActiveRoleCodesForUser(tenantId, userId)` (checks `TenantUserStatus.ACTIVE` and `ScopeStatus.ACTIVE`) and updated `ReportExportWorker.executeSingleJob` to fail closed if the requester is inactive or has no active roles.
   - **Regression Test:** `PhaseP5ReportingExportTest` (step 9: deactivates user and verifies `executeSingleJob` fails with `"inactive"`).

2. **REM-02 (P1 Security/API — CORS Preflight `Idempotency-Key` Header):**
   - **Gap:** `SecurityConfig.corsConfigurationSource` allowed `Authorization, Content-Type, X-FlowNexus-Client, X-Correlation-Id`, omitting `Idempotency-Key` used by Workflow submit, Manufacturing SalesOrder/Dispatch, and Reporting Export endpoints.
   - **Fix:** Added `"Idempotency-Key"` to `config.setAllowedHeaders(...)` in `SecurityConfig.java`.

3. **REM-03 (P1 Operations — Scheduled Report Execution Production Trigger):**
   - **Gap:** `ReportExportWorker.processDueSchedules()` existed without a `@Scheduled` trigger.
   - **Fix:** Added `@Scheduled(fixedDelayString = "${flownexus.reports.schedule-poll-interval-ms:60000}") public void scheduledSchedules()` gated by `workerEnabled && scheduleEnabled`.

4. **REM-04 (P2 Security — HTTP Security Headers):**
   - **Gap:** `SecurityConfig.securityFilterChain` did not explicitly configure `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, and `Referrer-Policy`.
   - **Fix:** Configured `.headers(...)` in `SecurityConfig.java` and verified headers via `MockMvc` in `PhaseP5ReportingExportTest`.

5. **REM-05 (P2 Operations — Graceful Shutdown, HikariCP Pool Bounds & `render.yaml` Cleanup):**
   - **Gap:** `application.yml` lacked `server.shutdown: graceful`, `spring.lifecycle.timeout-per-shutdown-phase: 30s`, and explicit HikariCP pool bounds; `render.yaml` contained a duplicate `SPRING_PROFILES_ACTIVE` key.
   - **Fix:** Added graceful shutdown + HikariCP bounds (`maximum-pool-size: 15`, `minimum-idle: 2`, `connection-timeout: 10000`) to `application.yml` and removed the duplicate key in `render.yaml`.
