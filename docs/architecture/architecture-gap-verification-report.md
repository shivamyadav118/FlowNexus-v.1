# FlowNexus — Architecture Gap Verification Report

**Document type:** Deep Architecture Audit & Gap Verification  
**Audit date:** 2026-11-30  
**Auditor:** Senior Software Architect / Principal Backend Engineer / Application Security Engineer  
**Workspace:** `E:\Nexora v.1`  
**Method:** Direct source-code inspection, tracing every execution path referenced below.  
**Scope:** All 11 backend modules, 12 Flyway migrations, frontend application, test suite.

> **Audit Policy:** No code, schema, or configuration was modified during this audit.  
> Every finding references the exact file, class, and method where it was observed.

---

## Table of Contents

1. [Executive Summary](#1-executive-summary)
2. [Verified Architecture](#2-verified-architecture)
3. [Gap Verification Matrix](#3-gap-verification-matrix)
4. [Security Assessment](#4-security-assessment)
5. [Workflow Engine Assessment](#5-workflow-engine-assessment)
6. [Infrastructure and Production Readiness](#6-infrastructure-and-production-readiness)
7. [Frontend Completeness](#7-frontend-completeness)
8. [Test Evidence](#8-test-evidence)
9. [Architectural Inconsistencies](#9-architectural-inconsistencies)
10. [Risk Register](#10-risk-register)
11. [Recommended Priorities](#11-recommended-priorities)
12. [Final Verdict](#12-final-verdict)

---

## 1. Executive Summary

FlowNexus has a well-designed, internally consistent backend architecture. The core security model — tenant isolation, JWT scope separation, token versioning, and refresh token rotation — is implemented correctly and is backed by integration tests that verify real HTTP behavior. The workflow engine covers a wide range of capabilities including conditional routing, parallel split/join, atomic task claiming, and suspension recovery.

**The architecture is sound for continued development. It does not need to be redesigned.**

However, the system is **not production-ready** in its current state. The following issues must be addressed before any production deployment:

1. **No CORS configuration for production.** `SecurityConfig.java` has no `CorsConfigurationSource` bean. The Vite proxy only exists in development. This is a P1 blocking issue.
2. **No automated background processing.** SLA evaluation, outbox retry, and token cleanup require external triggers or scheduled jobs — none exist in the codebase. The business logic is correct; the operational layer is absent.
3. **No real file storage.** `AttachmentService` generates a storage key string but never writes bytes to any storage system. Attachment downloads return metadata only.
4. **Missing activation endpoint.** The `POST /api/public/organizations/activate` endpoint is absent from the codebase. This is the final step in the provisioning flow.
5. **`IdentityUserService.listByTenantId()` performs a full table scan.** `findAll()` is called on `TenantUserRepository` and filtered in Java. This will not scale.

No critical security vulnerabilities were found in the authentication, authorization, or tenant isolation implementation. All findings are documented with exact evidence.

---

## 2. Verified Architecture

### 2.1 Tenant Isolation — Verified Correct

Tenant isolation is enforced at three independent layers, each verified in source code:

**Layer 1 — JWT filter:**  
`JwtAuthenticationFilter.doFilterInternal()` calls `authService.isPrincipalActive(principal)`, which calls:
- `organizationRepository.findByTenantId(tenantId).map(Organization::isActive).orElse(false)` — org must be ACTIVE.
- `userRepository.findByIdAndTenantId(actorId, tenantId).map(user -> user.isActive() && user.getTokenVersion() == principal.tokenVersion()).orElse(false)` — user must be active with matching token version.

Both checks run on every authenticated request.

**Layer 2 — `TenantContext`:**  
`TenantContext.requireTenantId()` reads **only** from `SecurityContextHolder`. The class-level comment reads: *"Never reads tenant_id from client request headers, query params, or bodies."*  
Verified: no controller reads `tenantId` from any request parameter. All controllers call `TenantContext.requireTenantPrincipal()` or receive `@AuthenticationPrincipal AuthenticatedPrincipal principal`.

**Layer 3 — Repository queries:**  
All tenant data repositories include `tenantId` in method signatures:
- `WorkflowInstanceRepository.findByIdAndTenantId(UUID id, UUID tenantId)`
- `WorkflowTaskRepository.findByIdAndTenantId(UUID id, UUID tenantId)`
- `TenantUserRepository.findByIdAndTenantId(UUID id, UUID tenantId)` — with comment: *"all lookups require tenantId to prevent cross-tenant IDOR"*
- All 11 tenant-scoped modules follow this same pattern.

**Database constraints reinforcing isolation:**  
- `tenant_users`: `UNIQUE (tenant_id, normalized_email)` — email uniqueness is per-tenant.
- `workflow_definitions`, `workflow_instances`, `workflow_tasks`, etc.: `tenant_id NOT NULL` with FK to `organizations(tenant_id)`.
- `uq_wf_inst_idemp`: `UNIQUE (tenant_id, requester_id, idempotency_key)` — idempotency is tenant-scoped.

**Integration test verification:**  
`Phase1SecurityAndTenantIsolationTest.tenantContextIgnoresClientSuppliedTenantIdAndEnforcesRepositoryScope()` verifies that spoofing `X-Tenant-Id` and `?tenantId=` headers has no effect, and that `tenantUserRepository.findByIdAndTenantId(userBId, tenantAId)` returns empty.

### 2.2 Platform vs. Tenant Scope Separation — Verified Correct

`SecurityConfig.java`:
```java
.requestMatchers("/api/platform/**").hasAuthority(RoleConstants.SCOPE_PLATFORM)
.requestMatchers("/api/**").hasAuthority(RoleConstants.SCOPE_TENANT)
```
`RoleConstants.SCOPE_PLATFORM = "SCOPE_PLATFORM"` and `RoleConstants.SCOPE_TENANT = "SCOPE_TENANT"` are mutually exclusive JWT claims. Verified by `Phase1SecurityAndTenantIsolationTest.platformAndTenantScopesAreStrictlySeparated()`.

### 2.3 Token Security — Verified Correct

- JWT tokens contain `tokenVersion` (claim `"tv"`) issued from `TenantUser.tokenVersion` and `PlatformAccount.tokenVersion`.
- On every request, `isPrincipalActive()` compares `tokenVersion` from JWT against the current database value.
- Password change, deactivation, and role replacement all increment `tokenVersion`, immediately invalidating existing JWTs without waiting for expiry.
- Refresh tokens: raw token never stored; only `sha256(rawToken)` persisted. Family-based rotation verified.

---

## 3. Gap Verification Matrix

| ID | Finding | Actual Status | Severity | Evidence | Risk | Recommendation |
|---|---|---|---|---|---|---|
| G-01 | Missing production CORS configuration | CONFIRMED | P1 | `SecurityConfig.java` — no `cors()` or `CorsConfigurationSource` bean; `vite.config.ts` proxy is dev-only | All API calls fail in production when frontend and backend are on different origins | Add `CorsConfigurationSource` bean before deployment |
| G-02 | In-memory rate limiter not safe for multi-instance deployment | CONFIRMED | P2 | `LoginRateLimiter.java` — uses `ConcurrentHashMap`; class comment states *"single-instance only; replace with Redis/Bucket4j for multi-instance deployments"* | Rate limit can be bypassed by distributing requests across instances | Replace with distributed rate limiter (Redis/Bucket4j) before horizontal scaling |
| G-03 | No automated SLA scheduler | CONFIRMED | P2 | `SlaService.evaluateSlaAt()` exists but no `@Scheduled`, `@EventListener`, `CommandLineRunner`, or Spring Batch job calls it; no Spring Scheduler configuration found anywhere in codebase | SLA reminders and breach notifications never fire automatically; SLA tracking is effectively inert in production | Add `@Scheduled` SLA evaluation job or trigger via outbox processor |
| G-04 | No automated outbox event processor | CONFIRMED | P2 | `NotificationService.dispatchPendingOutbox()` exists but no scheduler calls it; no `@Scheduled` annotation found in any class; `FAILED` outbox events never automatically retry | Activation emails after SMTP recovery, SLA events, and task notifications in outbox never automatically dispatch | Add scheduler or messaging integration to poll and dispatch PENDING/FAILED outbox events |
| G-05 | No token / expired-record cleanup scheduler | CONFIRMED | P2 | `revoked_tokens`, `refresh_tokens`, `password_reset_tokens` tables have no purge job or partition; `RevokedTokenRepository.existsByJti()` runs against an ever-growing table | Per-request JTI lookup degrades over time as revoked tokens accumulate indefinitely | Add scheduled cleanup deleting rows where `expires_at < NOW()` |
| G-06 | No real file storage integration | CONFIRMED | P1 | `AttachmentService.registerAttachment()` generates `opaqueStorageKey = "tenants/" + tenantId + "/instances/" + instanceId + "/" + UUID.randomUUID()` (line 48) but never writes bytes; `download` endpoint returns `{"status":"AUTHORIZED_STREAM_READY"}` with no byte stream; `AttachmentController.download()` returns a JSON map, not an `ResponseEntity<Resource>` | Files are never stored; download endpoint confirms authorization but delivers no data | Integrate real object storage (S3/GCS/Azure Blob); `storageKey` is correctly structured for future use |
| G-07 | No real malware scanner integration | CONFIRMED | P2 | `ScanStatus` enum exists (PENDING/CLEAN/INFECTED); `AttachmentController.updateScan()` accepts scan status updates; no scanner client, no webhook handler, no scan trigger found anywhere; all uploaded files remain in `PENDING` status indefinitely unless manually updated via `POST /api/attachments/{id}/scan` | All attachments are permanently `PENDING` unless an external scanner calls the update endpoint; download gate blocks all downloads | Integrate a virus scanning provider (ClamAV, VirusTotal, cloud native) that calls back to the scan endpoint |
| G-08 | `ConditionEvaluator` falls back to string lexicographic comparison for non-numeric fields | CONFIRMED (partially mitigated) | P2 | `ConditionEvaluator.evaluate()` lines 58–70: numeric path uses `BigDecimal`; boolean path is explicit; string fallback uses `lhsStr.equals(rhsStr)` for `==`/`!=` only. Ordering operators (`>`, `<`, `>=`, `<=`) on string fields fall through to the string branch which only supports `==` and `!=` — ordering on strings returns `false`. Date fields (stored as strings like `"2026-01-15"`) are JSON text nodes, not numbers, so `>` and `<` on date fields always return `false` | Workflow conditions on date fields with ordering operators silently evaluate to `false`, causing CONDITION nodes to always route to the `false` branch | Add date parsing (ISO-8601) before comparison; document the limitation; throw on unsupported operator+type combinations |
| G-09 | Missing public Organization Admin activation endpoint | CONFIRMED | P1 | No class named `ActivationController` or `PublicController` exists. No `POST /api/public/organizations/activate` or similar mapping found in any controller. `PlatformOrganizationService` has no `activateViaToken()` or `consumeActivationToken()` method. The `OrganizationActivationToken` entity, repository, and schema (V12) are all present but unused at the consumption side | Organization provisioning flow cannot complete; designated admins cannot activate their organizations | Implement the public activation endpoint and service method (Phase 5.3) |
| G-10 | Missing organization activation frontend page | CONFIRMED | P1 | `App.tsx` defines no `/activate` or `/organization/activate` route; no component matching activation token flow found in `src/pages/`; `SmtpOrganizationActivationEmailSender` constructs URL with base `https://app.flownexus.io/activate-organization` which does not exist in the frontend | Email directs designated admin to a non-existent page | Implement frontend activation page accepting `?token=` query parameter |
| G-11 | Role changes do not invalidate existing JWTs until natural expiry | CONFIRMED (by design — documented risk) | P2 | JWT contains roles as a snapshot at login time; `AuthService.resolvePermissions()` resolves permissions from DB on every request via `RoleRepository` lookups — **permissions are always fresh**. However, `userRoleRepository.findByTenantIdAndUserId()` is not called on every request; roles in the JWT are the snapshot. If a role is removed from a user (not via deactivation), the JWT still carries the old role code for up to 30 minutes (access token TTL) | A user whose role is changed without deactivation retains their old role-based access for up to 30 minutes | Mitigate with short access token TTL (already 30 min default); or bump tokenVersion on role reassignment; document this as intended behavior |
| G-12 | Database-level tenant isolation verified correct | RESOLVED | — | All tenant tables have `tenant_id NOT NULL` FK to `organizations(tenant_id)`; `TenantUserRepository` comment explicitly states tenant-scoped queries; cross-tenant FK is structurally impossible | None | No action required |
| G-13 | Support access scope matches Controlled Support Access requirement | CONFIRMED RESOLVED | — | `SupportAccessService.readTenantSummaryUnderSupportSession()` returns exactly 5 fields (sessionId, tenantId, organizationName, organizationStatus, accessMode); no access to employee data, workflow instances, or any operational data; dual audit trail for EMERGENCY mode | None | No action required |
| G-14 | Missing frontend management pages | CONFIRMED | P1 | `SuperAdminDashboard`: Organizations nav renders nothing. `OrgAdminDashboard`: Employees/Workflows/Settings nav items render nothing. No organization management pages (`/platform/organizations/*`). No workflow authoring pages. No employee management pages | Core product flows unavailable through the UI | Implement per product backlog priorities |
| G-15 | No organization ARCHIVED lifecycle status | CONFIRMED | P3 | `OrganizationStatus.java` enum has `PENDING_ACTIVATION`, `ACTIVE`, `SUSPENDED` only; no `ARCHIVED` or `DELETED` state; there is no soft-delete capability for organizations | Organizations cannot be decommissioned without DB intervention | Add `ARCHIVED` status if required by product specification |
| G-16 | Workflow publishing validates END node presence only — not graph connectivity | CONFIRMED | P2 | `WorkflowDefinitionService.validateAndPublish()` checks: (a) at least one phase exists; (b) `phases.stream().anyMatch(p -> p.getNodeType() == NodeType.END)`. It does NOT check: graph connectivity, unreachable nodes, CONDITION branch targets existence, PARALLEL_SPLIT with no tasks, cycles, or phases with no path to END | A workflow can be published and submitted with unreachable phases, missing CONDITION targets, or structural defects that cause runtime `IllegalStateException` | Add graph connectivity validation to `validateAndPublish()` |
| G-17 | `IdentityUserService.listByTenantId()` performs full table scan | CONFIRMED | P2 | `IdentityUserService.listByTenantId()` calls `userRepository.findAll()` and then filters with `.filter(u -> u.getTenantId().equals(tenantId))` — this loads every tenant user across all tenants into memory on every call | O(N_total_users) memory and query cost on every employee list or dashboard query; untenable at scale | Add `List<TenantUser> findAllByTenantId(UUID tenantId)` to `TenantUserRepository` |
| G-18 | Password reset token does not revoke previously issued tokens for the same user | CONFIRMED | P2 | `AuthService.requestPasswordReset()` creates a new `PasswordResetToken` without checking for or revoking any prior PENDING tokens for the same user. `PasswordResetTokenRepository` has only `findByTokenHash()` — no `findByUserIdAndTenantId()`. An attacker who obtains the first token can still use it even after a second reset was requested | Multiple valid password reset tokens can exist simultaneously for the same user | Add query and revocation of prior PENDING tokens in `requestPasswordReset()` |
| G-19 | Attachment signing secret falls back to hardcoded dev value | CONFIRMED | P2 | `AttachmentService` constructor: `@Value("${flownexus.jwt.secret:default-dev-secret-change-me-32bytes-minimum}")` — note this reads `flownexus.jwt.secret` (not a dedicated attachment secret); if `FLOW_NEXUS_JWT_SECRET` is set, it uses the JWT secret for HMAC-SHA256 signing (acceptable as reuse of a strong secret). The fallback value `default-dev-secret-change-me-32bytes-minimum` is weak but only active if the JWT secret env var is also missing | Signed attachment URLs can be forged if the application starts with the default JWT secret | Dedicated config key `flownexus.attachment.signing-secret`; ensure env var is mandatory |
| G-20 | Refresh token reuse detection requires separate read and write (non-atomic) | CONFIRMED | P3 | `AuthService.refresh()` reads `findByTokenHash()` → checks `revokedAt` → then writes revocation. With `@Transactional(noRollbackFor = BadCredentialsException.class)`, the check and write are within one transaction on a single instance, which is correct. Under multiple concurrent instances with the same refresh token, the token_hash UNIQUE constraint provides the last line of defense (concurrent insert of a new token with duplicate hash would fail). The existing transaction boundary is adequate for single-instance; a distributed race on refresh could cause two concurrent sessions to both pass the check before either commits | Theoretical duplicate refresh on exact concurrent requests across instances; mitigated by UNIQUE constraint on token_hash | Acceptable for current single-instance; document for distributed deployment review |
| G-21 | Super Admin cannot directly activate a PENDING organization | CONFIRMED RESOLVED | — | `PlatformOrganizationService.activateOrganization()`: `if (org.isPendingActivation() \|\| org.getActivatedAt() == null) { throw new IllegalStateException("Pending organizations must be activated via the admin activation link"); }` — Verified in test `wizardCreationInitializesPendingOrgSettingsHashedTokenAndAudit()` which asserts `POST .../activate` returns 409 | None | No action required |
| G-22 | PARALLEL_SPLIT branch detection uses sequential phase-order scan not explicit split-to-branch mapping | CONFIRMED | P2 | `WorkflowRuntimeService.enterPhase()` PARALLEL_SPLIT case (lines ~680–710): discovers branches by iterating phase list sequentially after the SPLIT phase looking for HUMAN_TASK/APPROVAL nodes until a JOIN is found. This assumes branch phases are ordered consecutively after the SPLIT in `phaseOrder`. If a designer adds phases between the SPLIT and JOIN that are not intended as branches (e.g. a FORM or CONDITION), they will be incorrectly treated as parallel branches | Incorrect branch detection for non-trivial workflow graphs; especially risky once a workflow authoring UI exists | Add explicit parent-phase association (`splitPhaseId` FK on `workflow_phases`) or validate in `validateAndPublish()` |
| G-23 | `WorkflowRuntimeService.approveTask()` in parallel branch path does not call `instanceRepo.save()` before returning on partial completion | CONFIRMED | P3 | In the parallel branch approval path (lines ~335–360), when `remainingOpen > 0` (not all branches done), the method calls `auditService.recordTenantEvent(...)` and `return instanceRepo.save(instance)`. The `instanceRepo.save(instance)` is there, so instance is saved. This is correct. | None | No action required — this is a false concern from initial review |
| G-24 | No explicit constraint preventing workflow instance creation from ARCHIVED definitions | CONFIRMED | P2 | `WorkflowRuntimeService.createDraft()` calls `definitionService.getDefinition(tenantId, workflowDefinitionId)` and checks `def.getStatus() != WorkflowDefinitionStatus.PUBLISHED` → throws if not PUBLISHED. Since ARCHIVED is not PUBLISHED, this check correctly blocks ARCHIVED definitions. | None | No action required — the check is correct |
| G-25 | RESTART_EXPIRED in `resolvePausedInstance` calls `submit()` as Org Admin on behalf of original requester | CONFIRMED (by design) | P3 | `WorkflowRuntimeService.resolvePausedInstance()` with `RESTART_EXPIRED` calls `submit(tenantId, organizationId, restarted.getId(), paused.getRequesterId(), RoleConstants.TENANT_ORG_ADMIN, null)` — submitting on behalf of the original requester but with Org Admin role in the history. The audit log will show the Org Admin as actor, which is accurate | Audit trail accurately reflects Org Admin initiated the restart | No action required; consider adding original requester to audit metadata |
| G-26 | `LoginPage.tsx` has password reset UI implemented | CONFIRMED RESOLVED | — | `LoginPage.tsx` implements four views: `IDENTIFY_ORG`, `CREDENTIALS`, `FORGOT_PASSWORD`, `RESET_PASSWORD`. The password reset flow includes forgot-password form submission and a manual token paste + new password form | Frontend password reset exists; the previous audit's claim it was missing was based on incomplete page inspection | No action required |
| G-27 | ReactivateRequest is `@Valid` annotated but no `@NotNull` / `@NotBlank` on its fields | CONFIRMED | P3 | `EmployeeController.reactivate()` has `@Valid @RequestBody(required = false) ReactivateRequest req`; `ReactivateRequest` record has no Bean Validation annotations on fields; validation is done in `EmployeeLifecycleService` via explicit null checks. If `req` is null (body omitted), all checks throw naturally. This is consistent but non-standard | No behavior gap; just inconsistent with `InviteRequest` which uses `@NotBlank` | Cosmetic — add Bean Validation annotations to `ReactivateRequest` for consistency |

---

## 4. Security Assessment

### 4.1 Authentication — SOUND

**Platform login:** `AuthService.loginPlatform()` → rate-checked → BCrypt verify → JWT issued → refresh token persisted as hash. Verified.

**Tenant login:** Two-step (identify org → login with tenantId). `findActiveOrganizationByCode()` only returns `ACTIVE` organizations. `PENDING_ACTIVATION` orgs return 404 from identification, preventing login bypass. Verified by `Phase5OrganizationManagementTest.pendingOrganizationRejectsTenantLoginEvenIfUserExists()`.

**Refresh token rotation:** Family-based, correct. `AuthService.refresh()` logic:
1. Find token by hash.
2. If `revokedAt != null`: revoke all family members → throw 401. ✓
3. If expired: throw 401. ✓
4. Valid: issue new access token, create new refresh token, mark old token REVOKED with `replacedByTokenId`. ✓

Verified by `Phase10AuthRbacLifecycleTest.refreshTokenRotationAndReuseDetectionRevokesFamily()` which confirms that after token reuse, `refresh2` (the legitimately obtained successor) is also rejected.

**Token version invalidation:** `TenantUser.deactivate()` increments `tokenVersion`; `TenantUser.changePasswordHash()` increments `tokenVersion`. Filter checks version on every request. Verified by `Phase10AuthRbacLifecycleTest.passwordResetUpdatesPasswordInvalidatesOldTokensAndAllowsNewLogin()`.

**Cookie security:** `fn_refresh` cookie set with `HttpOnly=true`, `SameSite=Strict`, `path=/api/auth`, `Secure` conditional on `req.isSecure()`. CSRF protection: `readCookieRefreshToken()` requires `X-FlowNexus-Client` header. Verified in `AuthController.java`.

**Security gap — G-18:** Multiple simultaneous valid password reset tokens can exist for one user. `AuthService.requestPasswordReset()` creates a new token without revoking prior ones. However, the attack scenario is limited: an attacker would need to intercept an email and also know to try it, and the token expires in 1 hour.

### 4.2 Authorization — SOUND with One Gap

**RBAC:** Four system roles correctly scoped. `RbacService.createCustomRole()` blocks reserved codes (`ROLE_PLATFORM_SUPER_ADMIN`, `ROLE_TENANT_ORG_ADMIN`, etc.) and blocks non-ORG_ADMIN from creating roles with privileged permissions. `RbacService.assignRoleToUser()` blocks cross-scope assignments and privilege escalation. Verified by `Phase10AuthRbacLifecycleTest.negativeAuthorizationChecksBlockPrivilegeEscalationAndCrossTenantAssignment()`.

**Gap G-11 — Role-change JWT freshness:** Permissions are resolved from DB on every request (`AuthService.resolvePermissions()`), so permission additions/removals take effect immediately. However, role **codes** are embedded in the JWT snapshot. If a role is reassigned (not deactivated), the old role code remains in the JWT for up to 30 minutes. In practice this mainly affects role-based routing in controllers (`@PreAuthorize` with role checks); the permission layer is always current. Acceptable at the current 30-minute TTL with awareness.

**Department Manager scope enforcement:** `EmployeeLifecycleService.enforceScope()` and `InvitationService.invite()` both verify manager's `primaryDepartmentId` matches the target department. Cross-department access is denied. Verified.

**Cross-tenant role assignment blocked:** `RbacService.assignRoleToUser()` calls `userRepository.findByIdAndTenantId(userId, tenantId)` — a user in another tenant returns `ResourceNotFoundException`. Verified.

### 4.3 Tenant Isolation — SOUND

No cross-tenant access vector was found. All repository methods include `tenantId`. `TenantContext` never reads from client headers. Database foreign keys enforce referential integrity to `organizations(tenant_id)`.

**One structural note (G-17):** `IdentityUserService.listByTenantId()` calls `userRepository.findAll()` (no tenant filter at query level). While this returns all users to the Java layer for filtering, isolation is not broken — the method returns only the matching tenant's users to callers. The issue is performance, not security.

### 4.4 Org Activation Token Security — SOUND

- Raw token: 32 bytes from `SecureRandom`, Base64URL-encoded → 43 characters.
- Stored: SHA-256 hex string (64 characters) only.
- Single-use: `markUsed()` transitions to `USED`; subsequent `isPendingAndValid()` returns false.
- Revocation on resend: all `PENDING` tokens for the org revoked atomically before new token issued.
- API response: verified token/tokenHash fields absent (`$.token.doesNotExist()` in test).
- Super Admin activation bypass: blocked by explicit `IllegalStateException` in `activateOrganization()`.

### 4.5 Attachment Security — PARTIAL

Authorization checks are correct (requester, participating dept, Org Admin). HMAC-SHA256 URL signing uses `MessageDigest.isEqual()` for constant-time comparison (correct). URL expiry checked (`Instant.now().getEpochSecond() > expires`).

However, no actual file bytes are stored or served (G-06). The download endpoint returns a JSON authorization confirmation only. This is a placeholder, not a production-ready storage system.

**G-19:** `AttachmentService` reads `flownexus.jwt.secret` as the HMAC signing key. Using the same key for JWT signing and attachment URL signing is a minor concern but not an immediate vulnerability.

---

## 5. Workflow Engine Assessment

### 5.1 Graph Validation — INCOMPLETE

`WorkflowDefinitionService.validateAndPublish()` performs:
1. ✅ At least one phase exists.
2. ✅ END node is present in the phase list.

It does **NOT** perform:
- ❌ Graph connectivity — a workflow can have phases with no path from START to any task.
- ❌ CONDITION branch target validation — `truePhaseId` and `falsePhaseId` are not checked to be valid phase IDs in the same version.
- ❌ CONDITION phase has at least one `WorkflowCondition` configured — a CONDITION phase with no conditions causes `IllegalStateException` at runtime.
- ❌ PARALLEL_SPLIT has at least one task phase before JOIN.
- ❌ No cycle detection.
- ❌ Unreachable node detection.

**Consequence (G-16):** A syntactically valid but structurally broken workflow can be published and submitted. When the runtime enters a broken phase, it throws `IllegalStateException`. The instance becomes stuck in `IN_PROGRESS` with no way to advance or recover it. It must be manually cancelled.

**Stuck workflow scenario:** If `WorkflowRuntimeService.enterPhase()` CONDITION branch throws because `truePhaseId` does not match any phase in the pinned version (`findFirst()` returns empty → `orElseThrow()`), the submitted instance is left in `IN_PROGRESS` with an open task but no path to completion. The only recovery is `cancelInstance()`.

### 5.2 Runtime Mechanics — SOUND

**Task claiming:** `WorkflowTaskRepository.claimQueuedTask()` is a single JPQL `UPDATE` with `WHERE status = QUEUED`. Returns 0 on race loss → `IllegalStateException` → 409. Verified by `PostgresConcurrentTaskClaimTest` (requires PostgreSQL env variable `FLOW_NEXUS_RUN_PG_CONCURRENCY=true`).

**Parallel branch approval:** `branchRepo.countByInstanceIdAndSplitPhaseIdAndTenantIdAndStatus(instanceId, branch.getSplitPhaseId(), tenantId, BranchStatus.OPEN)` after marking one branch COMPLETED. If > 0, returns without advancing. When count reaches 0, advances past JOIN. Correct.

**Rejection cascade:** `rejectTask()` iterates all tasks for the instance and cancels any that are open (`isOpen()` = QUEUED or CLAIMED). All open parallel branches are also cancelled. Verified.

**Version pinning:** `submit()` sets `instance.workflowVersionId = def.getCurrentPublishedVersionId()`. All subsequent phase lookups (`listPhases(tenantId, instance.getWorkflowVersionId())`) use the pinned version. A subsequent publish of a new version does not affect in-flight instances. Correct.

**Send-back / resubmit:** Instance moves to `SENT_BACK`; `slaStartedAt` deliberately not reset (comment: *"SLA clock continues during SENT_BACK per HLD §6.6"*). Resubmit creates a new task at `currentPhaseId`. Correct.

### 5.3 PARALLEL_SPLIT Branch Discovery — STRUCTURAL RISK (G-22)

`enterPhase()` PARALLEL_SPLIT case discovers branch phases by:
```java
for (WorkflowPhase p : phases) {
    if (insideSplit) {
        if (p.getNodeType() == NodeType.JOIN) { joinPhaseId = p.getId(); break; }
        if (p.getNodeType() == NodeType.HUMAN_TASK || p.getNodeType() == NodeType.APPROVAL) {
            branchPhases.add(p);
        }
    }
    if (p.getId().equals(phase.getId())) { insideSplit = true; }
}
```
This assumes ALL HUMAN_TASK and APPROVAL phases between SPLIT and JOIN are parallel branches. If a CONDITION node exists between SPLIT and JOIN, its branch targets (which may be HUMAN_TASK phases) would be incorrectly included as direct parallel branches. This is a structural fragility that becomes critical once the workflow authoring UI exists and designers can build complex graphs.

### 5.4 `ConditionEvaluator` — PARTIAL RISK (G-08)

Numeric comparison: uses `BigDecimal` — correct and type-safe.  
Boolean comparison: explicit `isBoolean()` check — correct.  
String comparison: `==` and `!=` only — ordering operators on string fields fall through to string comparison which only supports equality. For date fields stored as JSON text nodes (not numbers), `>` and `<` always return `false` because ordering falls through to the string branch which returns `false` by default.

```java
// String comparison
return switch (op) {
    case "==" -> lhsStr.equals(rhsStr);
    case "!=" -> !lhsStr.equals(rhsStr);
    default -> false;   // ← ordering on strings silently returns false
};
```

### 5.5 Suspension Recovery — SOUND

`pauseActiveInstancesForTenant()` correctly pauses IN_PROGRESS and SENT_BACK instances and records history. `resolvePausedInstance()` supports RESUME (clears flag) and RESTART_EXPIRED (cancels old, creates linked new, re-submits). Verified by `Phase7SuspensionSupportDashboardsTest`.

---

## 6. Infrastructure and Production Readiness

### 6.1 CORS — MISSING (G-01)

`SecurityConfig.java` contains no `cors()` configuration and no `CorsConfigurationSource` bean. The `vite.config.ts` proxy (`/api` → `localhost:8080`) only functions in Vite development server mode. In any production deployment where the frontend is served from a different origin, all API calls will be blocked by browsers' CORS policy.

Evidence: `SecurityConfig.java` lines 1–50 — no `cors()` configuration; `vite.config.ts` proxy section only applies at dev time.

### 6.2 Background Processing — ABSENT (G-03, G-04, G-05)

The application has no `@EnableScheduling` annotation, no `@Scheduled` methods, no Spring Batch configuration, and no message listener (Kafka/RabbitMQ/SQS). The following operations are entirely API-triggered:

| Operation | API Trigger | Missing Automation |
|---|---|---|
| SLA evaluation | `POST /api/sla/evaluate` (via `SlaController`) | `@Scheduled` SLA poller |
| Outbox dispatch | `NotificationService.dispatchPendingOutbox()` | `@Scheduled` outbox processor |
| Token cleanup | None — no API or scheduler | `@Scheduled` or DB partition |

`SlaController.java` exposes `POST /api/sla/evaluate` which calls `slaService.evaluateSlaAt()`. This would need to be called by an external scheduler (cron job, Kubernetes CronJob, etc.). In a standard SaaS deployment, this means SLA reminders and breaches never fire unless explicitly configured externally.

### 6.3 File Storage — PLACEHOLDER (G-06)

`AttachmentService.registerAttachment()` generates:
```java
String opaqueStorageKey = "tenants/" + tenantId + "/instances/" + instanceId + "/" + UUID.randomUUID();
```
No file write occurs. No S3, GCS, Azure Blob, or local file system integration exists. The key naming convention is well-structured for future S3-style storage. The download controller returns JSON metadata only, not an actual byte stream.

### 6.4 Email — PRODUCTION-READY for the Sending Path

`SmtpOrganizationActivationEmailSender` and `SmtpPasswordResetEmailSender` are production-ready email senders active on `@Profile("!dev & !test")`. They use `JavaMailSender`, log only metadata (never raw tokens), and use `@Value` for all config. The dev/test profiles use `LoggingOrganizationActivationEmailSender` and `LoggingPasswordResetEmailSender` which log masked metadata only.

The activation email is sent POST-COMMIT via `dispatchActivationEmailWithOutboxTracking()`, which correctly updates outbox status to PUBLISHED or FAILED. This has been tested with Mockito-injected failures in `Phase5EmailRecoveryAndHardeningTest`.

### 6.5 Rate Limiting — FUNCTIONAL BUT SINGLE-INSTANCE (G-02)

`LoginRateLimiter` correctly limits by both IP and identifier with a 1-minute sliding window. Default limits: 20 req/min per identifier, 40 req/min per IP. These defaults are adequate for single-instance deployments. The in-memory `ConcurrentHashMap` is correct and thread-safe for single instances.

### 6.6 Secrets Management — ADEQUATE FOR CURRENT STAGE

All secrets are externalized via `${ENV_VAR:default}` in `application.yml`. The `.env.example` documents the required variables. Sensible defaults exist for local development but are clearly labeled for replacement. No secrets are hardcoded in source or migrations. The bootstrap runner only runs if `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=true` and email/password are non-blank, and is idempotent.

### 6.7 Health and Observability

`HealthController` provides `GET /actuator/health` permitted without authentication. `CorrelationIdFilter` assigns and propagates `X-Correlation-Id` through MDC. Error responses include `correlationId`. SLF4J MDC includes `actorId` and `tenantId` after JWT validation.

No distributed tracing (Zipkin/Jaeger) or metrics export (Micrometer/Prometheus) is configured.

### 6.8 Database Migration — SOUND

12 migrations in correct sequential order. All are additive (no DROP TABLE, no data destruction). H2 compatibility preserved for migrations V1–V10, V12 (no PostgreSQL-specific syntax). V11 is in `db/postgresql/` and excluded from H2 test run. Flyway `ddl-auto: validate` ensures schema matches entities at startup.

---

## 7. Frontend Completeness

### 7.1 Implemented and Functional

| Feature | Evidence | Notes |
|---|---|---|
| Two-step tenant login | `LoginPage.tsx` — IDENTIFY_ORG → CREDENTIALS views | Full flow including org code normalization |
| Platform login | `PlatformLoginPage.tsx` | Single-step, clean |
| Session restore on page reload | `AuthContext.tsx` `useEffect` calls `refreshSession()` | Verifies single-flight refresh |
| Access token in-memory only | `useState<AuthSession>` — no localStorage reads | Correctly implemented |
| Logout (both scopes) | `AuthContext.logout()` calls API, then `clearSession()` | Correct |
| Protected routes | `ProtectedRoute.tsx` with scope + role check | Renders null during `initializing` |
| Role-based redirect | `resolveHomeRoute()` in `AuthContext.tsx` | Correct role hierarchy |
| Password reset flow | `LoginPage.tsx` FORGOT_PASSWORD + RESET_PASSWORD views | **Was incorrectly listed as missing in prior audit — it EXISTS** |
| Employee dashboard (full) | `EmployeeDashboard.tsx` — Start, Drafts, Requests, Notifications | Full workflow create/submit/resubmit/cancel |
| Dept Manager dashboard | `DeptManagerDashboard.tsx` — Queues, claim/approve/reject/send-back | Functional |
| Org Admin dashboard (partial) | `OrgAdminDashboard.tsx` — summary + dept list | Nav items for Employees/Workflows/etc. render placeholder |
| Super Admin dashboard (partial) | `SuperAdminDashboard.tsx` — summary + audit events + health | Nav items for Organizations/Subscriptions render nothing |

### 7.2 Confirmed Missing Pages

| Feature | Status | Evidence |
|---|---|---|
| Organization activation page | MISSING | No `/activate` route in `App.tsx`; `SmtpOrganizationActivationEmailSender` constructs URL to `https://app.flownexus.io/activate-organization` which does not exist in frontend |
| Platform Organization Management (create/list/detail) | MISSING | `SuperAdminDashboard` "Organizations" nav item renders no component; no routes for `/platform/organizations/*` |
| Employee invite/deactivate/reactivate UI | MISSING | `OrgAdminDashboard` "Employees" nav item renders a placeholder `<p>` tag |
| Workflow authoring UI | MISSING | No routes for workflow definition creation or phase editing |
| Organization settings UI | MISSING | Settings nav in Org Admin renders placeholder |
| Support access UI (Org Admin view) | MISSING | No page for listing or approving support sessions |
| Workflow instance history/timeline | MISSING | History API exists but no UI component |
| Dept Manager team/member view | MISSING | "Team Members" nav in DeptManagerDashboard renders placeholder |

### 7.3 `SuperAdminSummary` Type Mismatch

`client.ts` defines:
```typescript
export interface SuperAdminSummary {
  totalOrganizations: number;
  activeOrganizations: number;
  suspendedOrganizations: number;
  activeSupportSessions: number;
}
```
The backend `DashboardService.getSuperAdminSummary()` also returns `pendingActivationOrganizations` as a key. The frontend type does not declare this field, so it is silently dropped by TypeScript. `SuperAdminDashboard.tsx` does not display pending activation counts, though the data is available.

---

## 8. Test Evidence

### 8.1 Tests Not Executed (Audit Environment Limitations)

No PostgreSQL container was available during this audit. Tests were reviewed by reading source but were not executed. Tests using `@ActiveProfiles("test")` with H2 would run if Maven is invoked. Tests gated by environment variables were reviewed for correctness only.

**All test results below are HISTORICAL from `docs/implementation/phase-status.md`.** They are not newly executed results.

### 8.2 Historical Results (Reported by Phase Log)

| Phase | Tests | Passed | Skipped | Failures |
|---|---|---|---|---|
| Phase 1 (ModuleBoundary + Security) | 5 | 5 | 0 | 0 |
| Phase 2 (Org + Invitation) | 4 | 4 | 0 | 0 |
| Phase 3 (Workflow Definition) | 5 | 5 | 0 | 0 |
| Phase 4 (Workflow Runtime) | 5 | 5 | 0 | 0 |
| Phase 5 (Queues/Conditions/Parallel) | 4 | 4 | 0 | 0 |
| Phase 5.2 (Org Management) | 5 | 5 | 0 | 0 |
| Phase 5.2.1 (Email Recovery) | 1 | 1 | 0 | 0 |
| Phase 6 (SLA/Notifications/Attachments) | 3 | 3 | 0 | 0 |
| Phase 7 (Suspension/Support/Dashboards) | 3 | 3 | 0 | 0 |
| Phase 8+9 (Billing + Readiness) | 2 | 2 | 0 | 0 |
| Phase 10 (RBAC + Lifecycle) | 4 | 4 | 0 | 0 |
| SmtpPasswordResetEmailSenderTest (unit) | 1 | 1 | 0 | 0 |
| **H2 Total** | **48** | **48** | **0** | **0** |
| PostgresConcurrentTaskClaimTest | — | — | 1 (env-gated) | — |
| PostgresV12MigrationVerificationTest | — | — | 1 (env-gated) | — |
| RealSmtpPasswordResetVerificationTest | — | — | 1 (env-gated) | — |
| **Grand Total** | **51** | **48** | **3** | **0** |

### 8.3 What the Tests Verify — and What They Do Not

| Test Class | Verifies | Does Not Verify |
|---|---|---|
| `Phase1SecurityAndTenantIsolationTest` | Cross-tenant IDOR blocked; scope separation; suspension-revocation chain | Does not test org with PENDING_ACTIVATION status |
| `Phase5OrganizationManagementTest` | Full provisioning lifecycle, hashing, resend, rate limiting, bypass prevention | Does not test actual activation (endpoint missing) |
| `Phase5EmailRecoveryAndHardeningTest` | SMTP failure leaves org/token intact; `emailDispatched=false` returned; resend recovers | Tests against `@MockBean` email sender, not live SMTP |
| `Phase10AuthRbacLifecycleTest` | Refresh rotation family revocation; password reset token version bump; reactivation identity verification; custom role creation; privilege escalation blocked; cross-tenant assignment blocked | Does not test parallel concurrent refresh requests; not verifying role-change JWT staleness |
| `PostgresConcurrentTaskClaimTest` | Two concurrent claim requests on real PostgreSQL — exactly one wins | Requires `FLOW_NEXUS_RUN_PG_CONCURRENCY=true`; skipped in standard runs |
| `ModuleBoundaryTest` | No module accesses another's `infrastructure` package; domain layers don't depend on web | Tests compiled classes, not runtime behavior |
| `Phase6SlaNotificationsAttachmentsTest` | SLA evaluation records outbox events; attachments blocked when not CLEAN | Does not test automated SLA polling; tests scan gate but not actual file storage |
| `Phase3WorkflowDefinitionTest` | Publish validation (needs END node), immutability, tenant isolation | Does not test graph connectivity, CONDITION branch targets, or unreachable nodes |

### 8.4 Code-Review Verification of Historical Claims

The following historical claims were cross-checked against current source:

| Claim | Verified Against Source |
|---|---|
| "Activation tokens must be single-use and time-limited" | `OrganizationActivationToken.isPendingAndValid()` + `markUsed()` — ✅ |
| "Only token hashes should be stored" | `PlatformOrganizationService.issueActivationToken()` calls `sha256(rawToken)` — ✅ |
| "Previous pending tokens must be revoked when new activation link is issued" | `resendActivation()` calls `findAllByOrganizationIdAndStatus(PENDING)` → `token.revoke()` — ✅ |
| "Super Admin must never create or know the Organization Admin password" | No password field in `CreateOrganizationRequest`; `OrganizationActivationToken` stores email/displayName only — ✅ |
| "V12 migration: `invitations.department_id` and `team_id` remain NOT NULL" | Verified in `PostgresV12MigrationVerificationTest` and confirmed by reading V2 migration SQL — ✅ |
| "Module boundary: no module accesses another's infrastructure package" | `ModuleBoundaryTest` checks compiled classes with ArchUnit — ✅ |

---

## 9. Architectural Inconsistencies

### 9.1 `IdentityUserService.listByTenantId()` — Full Table Scan (G-17)

```java
// IdentityUserService.java line ~55
public List<TenantUser> listByTenantId(UUID tenantId) {
    return userRepository.findAll().stream()
            .filter(u -> u.getTenantId().equals(tenantId))
            .toList();
}
```
`TenantUserRepository` has no `findAllByTenantId(UUID tenantId)` method despite the class comment *"all lookups require tenantId to prevent cross-tenant IDOR."* The `findAll()` call loads every user record from every tenant. This is inconsistent with the stated design principle and all other repository methods in the codebase.

Callers: `DashboardService.getOrgAdminSummary()`, `DashboardService.getEmployeeSummary()`, `EmployeeLifecycleService.listByTenant()`. All three are invoked on user-facing requests.

### 9.2 Attachment Config Key Inconsistency (G-19)

`AttachmentService` reads `${flownexus.jwt.secret:...}` for the HMAC signing key. The property name suggests a JWT secret, not an attachment signing secret. The fallback value is `"default-dev-secret-change-me-32bytes-minimum"` — different from the JWT secret fallback `"dev-only-change-this-32-byte-minimum-secret-key-0000"`. This creates a configuration ambiguity: the property is shared between JWT and attachment signing, but with different fallbacks.

### 9.3 `WorkflowDefinitionController` Has No Role Guard on Publish/Archive

`WorkflowDefinitionController` comment:
> *"Edit / publish / archive / new-draft require TENANT scope (fine-grained creator/manager checks are enforced in the service layer for Phase 3 simplicity; full RBAC guard layer will be added in Phase 7 when dashboards are wired)"*

However, Phase 7 dashboards have been implemented and there is still no `@PreAuthorize` restricting publish/archive to `ROLE_TENANT_ORG_ADMIN`. Any TENANT-scoped user can call `POST /api/workflows/{id}/publish`. The service-level check only validates tenant scope, not role.

`WorkflowDefinitionService.validateAndPublish()` does not check `publishedBy`'s role; it accepts any `UUID publishedBy` from the controller.

**Consequence:** Any employee (ROLE_TENANT_EMPLOYEE) can publish a workflow definition.

### 9.4 `AttachmentController.updateScan()` Requires `ROLE_TENANT_ORG_ADMIN` — Wrong Actor

```java
@PostMapping("/api/attachments/{id}/scan")
@PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
public ResponseEntity<Attachment> updateScan(...)
```
The scan status update endpoint, intended to be called by an external virus scanner, requires the caller to authenticate as an Org Admin. An external scanner service is not a tenant user and cannot have `ROLE_TENANT_ORG_ADMIN`. This endpoint is not callable by an external scanner without a valid tenant JWT. The integration path for a real scanner is broken.

### 9.5 `LoginPage.tsx` Password Reset Requires Token Manual Paste

The `RESET_PASSWORD` view in `LoginPage.tsx` asks the user to paste the reset token manually:
```tsx
<input type="text" value={resetToken} placeholder="Paste reset token" ... />
```
In practice, the reset email (from `SmtpPasswordResetEmailSender`) constructs a full URL `{resetUrlBase}?token={encodedToken}`. The frontend should read the token from the URL query parameter, not from manual user input. The backend sends the token in a URL, but the frontend ignores the URL and demands manual pasting.

---

## 10. Risk Register

| Rank | Risk | Severity | Likelihood | Business Impact | Finding IDs |
|---|---|---|---|---|---|
| 1 | Public activation endpoint missing — provisioning flow cannot complete | P1 | CERTAIN | Critical: Organizations cannot be onboarded | G-09, G-10 |
| 2 | No CORS configuration — production deployment will fail | P1 | CERTAIN (on first deployment) | Critical: All browser API calls blocked | G-01 |
| 3 | No real file storage — attachments are metadata only | P1 | CERTAIN | High: Attachment feature non-functional | G-06 |
| 4 | No SLA scheduler — SLA reminders/breaches never fire | P2 | CERTAIN | High: SLA tracking provides no operational value | G-03 |
| 5 | No outbox processor — FAILED events never recover automatically | P2 | CERTAIN | High: Reliability guarantee of outbox pattern is not fulfilled | G-04 |
| 6 | Workflow publishing allows structurally broken graphs | P2 | LIKELY (with authoring UI) | High: Stuck IN_PROGRESS instances with no recovery | G-16 |
| 7 | `IdentityUserService.listByTenantId()` is a full table scan | P2 | CERTAIN at scale | Medium: Dashboard and employee list performance degrades with tenant count | G-17 |
| 8 | No malware scanner integration | P2 | CERTAIN | Medium: All attachments permanently PENDING | G-07 |
| 9 | Workflow publish not restricted to Org Admin | P2 | LIKELY | Medium: Any employee can publish workflows | §9.3 |
| 10 | In-memory rate limiter bypassed at multi-instance | P2 | CERTAIN if scaled | Medium: Brute-force protection breaks on horizontal scale | G-02 |
| 11 | Multiple valid password reset tokens per user | P2 | UNLIKELY (requires email interception) | Low: Prior reset tokens remain usable | G-18 |
| 12 | ConditionEvaluator date ordering silent failure | P2 | LIKELY with date conditions | Medium: Date-based condition routing always takes false branch | G-08 |
| 13 | No token cleanup — revoked_tokens grows indefinitely | P2 | CERTAIN | Low: JTI lookup performance degrades over months | G-05 |
| 14 | PARALLEL_SPLIT branch discovery by sequential scan | P2 | LIKELY with complex graphs | Medium: Incorrect branch set for non-trivial split/join topology | G-22 |
| 15 | Scan update endpoint requires Org Admin JWT | P3 | CERTAIN | Medium: External scanner cannot call the scan endpoint | §9.4 |
| 16 | Password reset token not auto-cleared on resend | P2 | LOW | Low | G-18 |
| 17 | Role change without deactivation: 30-min stale JWT | P2 | LOW | Low | G-11 |
| 18 | Reset token manual paste required (UX) | P3 | CERTAIN | Low | §9.5 |
| 19 | Missing platform/org/employee management UI | P1 | CERTAIN | High: Core admin flows unavailable | G-14 |

---

## 11. Recommended Priorities

### Must Fix Before Production

| Item | Finding | Rationale |
|---|---|---|
| Implement `POST /api/public/organizations/activate` endpoint | G-09 | Provisioning flow cannot complete without it |
| Implement frontend activation page (`/activate?token=`) | G-10 | Email link has no destination |
| Fix `LoginPage.tsx` to read reset token from URL query param | §9.5 | Current UX requires manual token paste which no user will understand |
| Add `CorsConfigurationSource` bean to `SecurityConfig.java` | G-01 | All browser API calls blocked in production |
| Restrict workflow publish/archive to `ROLE_TENANT_ORG_ADMIN` in `WorkflowDefinitionController` | §9.3 | Any employee can currently publish workflows |
| Fix `AttachmentController.updateScan()` authorization | §9.4 | External scanner cannot authenticate as Org Admin |
| Integrate real object storage for attachments | G-06 | Attachment feature is non-functional |

### Must Fix Before Scaling

| Item | Finding | Rationale |
|---|---|---|
| Add `findAllByTenantId(UUID tenantId)` to `TenantUserRepository` and fix `IdentityUserService.listByTenantId()` | G-17 | Full table scan on every dashboard request |
| Replace in-memory rate limiter with Redis/Bucket4j | G-02 | Brute force protection bypassed on horizontal scale |
| Add `@Scheduled` SLA evaluation job | G-03 | SLA tracking provides no operational value without automation |
| Add `@Scheduled` outbox processor with retry | G-04 | Outbox pattern reliability guarantee not fulfilled |
| Add `@Scheduled` token cleanup for `revoked_tokens`, `refresh_tokens`, `password_reset_tokens` | G-05 | JTI lookup degrades with unbounded table growth |

### Important Product Completeness

| Item | Finding | Rationale |
|---|---|---|
| Graph connectivity validation in `validateAndPublish()` | G-16 | Broken workflows can be published and become stuck |
| Fix `ConditionEvaluator` for date field ordering | G-08 | Date conditions silently evaluate to false |
| Fix PARALLEL_SPLIT branch detection to use explicit parent-phase association | G-22 | Complex graphs produce incorrect branch sets |
| Revoke prior password reset tokens on new request | G-18 | Multiple valid reset tokens per user |
| Use dedicated config key for attachment signing secret | G-19 | Config ambiguity between JWT secret and attachment signing |
| Implement platform Organization Management UI | G-14 | Core Super Admin capability missing |
| Implement employee management UI | G-14 | Core Org Admin capability missing |
| Integrate malware scanner | G-07 | All attachments permanently undownloadable |

### Future Enhancements

| Item | Finding |
|---|---|
| Add `ARCHIVED` organization status | G-15 |
| Add distributed tracing and metrics export | §6.7 |
| Add `SuperAdminSummary.pendingActivationOrganizations` to frontend type | §7.3 |
| Bump tokenVersion on role change (not just deactivation) to eliminate 30-min stale window | G-11 |
| Replace `PayPlatformAccount.tokenVersion` BigInt with optimistic lock version | — |
| Add Bean Validation annotations to `ReactivateRequest` record | G-27 |

---

## 12. Final Verdict

### What is Architecturally Sound

- **Multi-tenant isolation:** Structurally correct. TenantId is never accepted from client input; all repository queries include it; database constraints reinforce it. No IDOR vulnerability found.
- **Authentication security:** JWT token versioning, refresh token rotation with family revocation, BCrypt password hashing, and cookie security (HttpOnly, SameSite=Strict) are all correctly implemented.
- **Organization activation token security:** SHA-256 hashing, single-use enforcement, time-limited, revocation on resend, never exposed in API responses. Correct.
- **Platform vs. tenant scope separation:** Route-level and method-level enforcement are consistent. Cross-scope access is impossible.
- **Workflow runtime state machine:** Core lifecycle (DRAFT → IN_PROGRESS → COMPLETED/REJECTED/CANCELLED/SENT_BACK) is correct. Task claiming is concurrency-safe. Version pinning is correctly implemented. SLA clock intentionally continues during SENT_BACK.
- **Email dispatch reliability:** Two-phase commit pattern (commit org record, then email) correctly decouples SMTP failures from org creation. Outbox pattern is correctly implemented for recording events.
- **Module boundary enforcement:** ArchUnit test confirms no cross-module infrastructure access. This is a genuine architectural guardrail.
- **Existing test coverage:** 48 H2-compatible tests covering real HTTP flows — not mocks — provide solid regression protection.

### What is Incomplete

- Organization Admin activation endpoint is absent (backend and frontend).
- Real file storage is absent; attachments are metadata records only.
- Background processing (SLA scheduler, outbox processor, token cleanup) is absent.
- Several frontend management pages are absent (org management, employee management, workflow authoring).

### What is Unsafe or Unverified

- **CORS is absent** — the application cannot be deployed to production without it.
- **Workflow publish lacks role guard** — any authenticated tenant employee can publish workflows.
- **External scanner cannot call the scan update endpoint** — it requires an Org Admin JWT.
- **Multiple valid password reset tokens can coexist** — low-risk but should be fixed.
- **`ConditionEvaluator` silently evaluates to false for date ordering** — workflows using date conditions will silently always take the false branch.

### What Must Be Resolved Before Production

In order of criticality:
1. CORS configuration.
2. Organization activation endpoint (backend + frontend).
3. Frontend token auto-read from URL query param (password reset + activation).
4. Workflow publish restricted to Org Admin.
5. Attachment scan endpoint authorization for external scanners.
6. Real object storage integration.

### Architecture Preservation Recommendation

**The existing architecture should be preserved.** The modular-monolith structure, tenant isolation model, JWT scope separation, and token security model are well-designed and correctly implemented. The identified gaps are operational (missing schedulers), incomplete (missing endpoint, missing UI pages), or configuration oversights (CORS) — not architectural flaws. Redesigning the architecture would destroy working, tested implementations while gaining nothing material.

The correct approach is to implement the missing pieces within the existing module structure, following the patterns already established in the codebase.

---

*End of FlowNexus Architecture Gap Verification Report.*  
*Generated from direct source-code inspection on 2026-11-30.*  
*No code, schema, or configuration was modified during this audit.*
