# FlowNexus — Security & Architecture Correction Specification

**Document type:** Security Hardening & Architecture Correction Specification  
**Date:** 2026-11-30  
**Workspace:** `E:\Nexora v.1`  
**Status:** Specification — not yet implemented  
**Prerequisite documents:**
- `docs/architecture/PROJECT_CONTEXT_AND_ARCHITECTURE_AUDIT.md`
- `docs/architecture/architecture-gap-verification-report.md`

> **Audit policy:** All findings in this document were verified against actual source code before being accepted or rejected. File paths, class names, and method names are exact. No code was modified during preparation of this specification.

---

## Table of Contents

1. [Executive Summary](#1-executive-summary)
2. [Existing Architecture and Relevant Modules](#2-existing-architecture-and-relevant-modules)
3. [Verified Findings](#3-verified-findings)
4. [Security Correction Specifications](#4-security-correction-specifications)
5. [Multi-Tenant Integrity Specifications](#5-multi-tenant-integrity-specifications)
6. [Organization Activation Specifications](#6-organization-activation-specifications)
7. [Workflow Reliability Specifications](#7-workflow-reliability-specifications)
8. [Background Processing Specifications](#8-background-processing-specifications)
9. [Attachment Security Specifications](#9-attachment-security-specifications)
10. [Production Infrastructure Specifications](#10-production-infrastructure-specifications)
11. [Frontend Integration Specifications](#11-frontend-integration-specifications)
12. [API Contract Changes](#12-api-contract-changes)
13. [Database and Migration Impact Assessment](#13-database-and-migration-impact-assessment)
14. [Acceptance Criteria](#14-acceptance-criteria)
15. [Positive and Negative Test Cases](#15-positive-and-negative-test-cases)
16. [PostgreSQL Concurrency Test Scenarios](#16-postgresql-concurrency-test-scenarios)
17. [Backward Compatibility Considerations](#17-backward-compatibility-considerations)
18. [Implementation Dependencies](#18-implementation-dependencies)
19. [Risk and Priority Matrix](#19-risk-and-priority-matrix)
20. [Open Questions Requiring Product Owner Approval](#20-open-questions-requiring-product-owner-approval)

---

## 1. Executive Summary

This specification defines corrections for seventeen confirmed findings across authentication, authorization, workflow reliability, background processing, attachment storage, and production infrastructure.

**The existing modular-monolith architecture is architecturally sound and must be preserved.** No redesign is required. All corrections are additive or narrowly targeted.

### Classification of work

**P1 — Must fix before any feature reaches production users:**
- SEC-01: Workflow publish/archive has no role restriction — any tenant employee can publish a workflow.
- SEC-02: Attachment scan update endpoint requires Org Admin JWT, making external scanner integration impossible.
- SEC-03: Password reset link token must be read from URL query parameter, not manually pasted.
- ACT-01: Organization Admin public activation endpoint is entirely absent (backend + frontend).
- INF-01: No CORS configuration — all browser API calls fail in a production deployment.

**P1 — Must fix before provisioning flow can be used:**
- SEC-04: Multiple valid password reset tokens per user (low exploit risk; high correctness risk).
- SEC-05: Role assignment and removal do not bump `tokenVersion`, creating a stale-privilege window.

**P2 — Must fix before scaling or broad operational rollout:**
- DB-01: `IdentityUserService.listByTenantId()` performs a full cross-tenant table scan.
- BG-01 through BG-05: All background processing is absent (SLA, outbox, token cleanup).
- ATT-01: Attachment file storage is a placeholder; no bytes are ever written or served.
- WF-01: Workflow graph validation is insufficient; broken graphs can be published and become stuck.
- WF-02: `ConditionEvaluator` silently evaluates to `false` for date ordering and unsupported types.
- WF-03: PARALLEL_SPLIT branch discovery relies on sequential phase-order scan, not explicit mapping.
- INF-02: In-memory rate limiter is not safe for multi-instance deployments.

**P3 — Future enhancements:**
- INF-03: Dedicated attachment signing-secret configuration key.
- INF-04: Structured observability (distributed tracing, metrics).
- DB-02: `ARCHIVED` organization lifecycle status.

### Decisions requiring Product Owner approval

Eleven open questions are listed in [Section 20](#20-open-questions-requiring-product-owner-approval). The most consequential are:
- Whether role changes should bump `tokenVersion` (affects all active sessions of reassigned users).
- The permitted node-type combinations and cycle behavior for the workflow graph.
- The production object-storage provider.
- Whether to introduce Spring Scheduling or an external scheduler for background processing.
- The scanner webhook authentication model.

---

## 2. Existing Architecture and Relevant Modules

### 2.1 Module inventory (verified)

| Module | Package | Relevant to |
|---|---|---|
| `identity` | `com.flownexus.modules.identity` | SEC-01–05, DB-01 |
| `platform` | `com.flownexus.modules.platform` | ACT-01 |
| `organization` | `com.flownexus.modules.organization` | SEC-05 |
| `workflowdefinition` | `com.flownexus.modules.workflowdefinition` | WF-01, WF-02, WF-03 |
| `workflowruntime` | `com.flownexus.modules.workflowruntime` | WF-02, WF-03 |
| `notifications` | `com.flownexus.modules.notifications` | BG-01, BG-02 |
| `sla` | `com.flownexus.modules.sla` | BG-03 |
| `attachments` | `com.flownexus.modules.attachments` | SEC-02, ATT-01 |
| `sharedkernel` | `com.flownexus.sharedkernel` | INF-01, INF-02 |

### 2.2 Key source files referenced

- `AuthService.java` — `modules/identity/application/`
- `IdentityUserService.java` — `modules/identity/application/`
- `RbacService.java` — `modules/identity/application/`
- `JwtTokenService.java` — `modules/identity/application/`
- `JwtAuthenticationFilter.java` — `modules/identity/infrastructure/`
- `TenantUserRepository.java` — `modules/identity/infrastructure/`
- `PasswordResetTokenRepository.java` — `modules/identity/infrastructure/`
- `WorkflowDefinitionController.java` — `modules/workflowdefinition/api/`
- `WorkflowDefinitionService.java` — `modules/workflowdefinition/application/`
- `ConditionEvaluator.java` — `modules/workflowruntime/application/`
- `WorkflowRuntimeService.java` — `modules/workflowruntime/application/`
- `AttachmentController.java` — `modules/attachments/api/`
- `AttachmentService.java` — `modules/attachments/application/`
- `NotificationService.java` — `modules/notifications/application/`
- `SlaService.java` — `modules/sla/application/`
- `PlatformOrganizationService.java` — `modules/platform/application/`
- `OrganizationActivationTokenRepository.java` — `modules/platform/infrastructure/`
- `SecurityConfig.java` — `modules/identity/infrastructure/`
- `LoginPage.tsx` — `apps/web/src/pages/`
- `App.tsx` — `apps/web/src/`

---

## 3. Verified Findings

The following table summarizes all confirmed findings from direct source code inspection. Items marked "Previously reported — verified correct" were checked in this audit but found to be already sound.

| ID | Finding | Source Evidence | Priority |
|---|---|---|---|
| SEC-01 | Workflow publish/archive unrestricted — any tenant employee can call these endpoints | `WorkflowDefinitionController.java` — `@PreAuthorize("hasAuthority('SCOPE_TENANT')")` only; no role check | P1 |
| SEC-02 | Attachment scan update requires `ROLE_TENANT_ORG_ADMIN` — external scanner cannot authenticate | `AttachmentController.java` lines 29–36 | P1 |
| SEC-03 | Password reset frontend reads token from manual paste, not URL query param | `LoginPage.tsx` RESET_PASSWORD view — `value={resetToken}` from state, not URL | P1 |
| SEC-04 | Multiple valid password reset tokens can coexist for the same user | `AuthService.requestPasswordReset()` — no revocation of prior tokens; `PasswordResetTokenRepository` has no `findByTenantIdAndUserId` | P1 |
| SEC-05 | Role assignment/removal does not bump `tokenVersion` | `IdentityUserService.assignRole()`, `clearUserRoles()`, `replaceUserRoles()` — none call `user.bumpTokenVersion()` | P2 |
| ACT-01 | Organization Admin public activation endpoint absent | No controller with `POST /api/public/*/activate`; `PlatformOrganizationService` has no `activateViaToken()` | P1 |
| ACT-02 | Activation frontend page absent | `App.tsx` — no `/activate` route | P1 |
| DB-01 | `IdentityUserService.listByTenantId()` calls `findAll()` and filters in Java | `IdentityUserService.java` line ~55: `userRepository.findAll().stream().filter(...)` | P2 |
| WF-01 | Workflow graph validation insufficient — only checks END node presence | `WorkflowDefinitionService.validateAndPublish()` — no connectivity check, no CONDITION target validation, no empty-condition check | P2 |
| WF-02 | `ConditionEvaluator` silently returns `false` for ordering ops on non-numeric fields | `ConditionEvaluator.java` string branch: `default -> false` | P2 |
| WF-03 | PARALLEL_SPLIT branch discovery by sequential phase-order scan | `WorkflowRuntimeService.enterPhase()` PARALLEL_SPLIT case — iterates phases sequentially | P2 |
| BG-01 | No automated outbox processor | No `@Scheduled`, no `@EnableScheduling` found anywhere | P2 |
| BG-02 | No automated SLA evaluation | `SlaService.evaluateSlaAt()` exists but nothing calls it automatically | P2 |
| BG-03 | No token cleanup scheduler | `revoked_tokens`, `refresh_tokens`, `password_reset_tokens` grow unbounded | P2 |
| ATT-01 | Attachment storage is placeholder — no file bytes written | `AttachmentService.registerAttachment()` generates a key string but writes nothing | P1 |
| INF-01 | No CORS configuration | `SecurityConfig.java` — no `cors()` or `CorsConfigurationSource` bean | P1 |
| INF-02 | In-memory rate limiter unsafe for multi-instance | `LoginRateLimiter.java` — `ConcurrentHashMap`; class comment confirms limitation | P2 |
| INF-03 | Attachment signing secret shares config key with JWT secret | `AttachmentService` `@Value("${flownexus.jwt.secret:...}")` | P3 |
| — | Refresh token rotation (family revocation) — VERIFIED SOUND | `AuthService.refresh()` + `Phase10AuthRbacLifecycleTest` | — |
| — | Tenant isolation (all repositories) — VERIFIED SOUND | All repos include `tenantId` parameter; `TenantContext` server-derived only | — |
| — | Org activation token hashing and single-use — VERIFIED SOUND | `sha256(rawToken)` stored only; `markUsed()` enforced | — |
| — | PENDING_ACTIVATION login bypass prevention — VERIFIED SOUND | `findActiveOrganizationByCode()` filters to ACTIVE only | — |
| — | Super Admin direct activation bypass prevention — VERIFIED SOUND | `activateOrganization()` throws for PENDING orgs | — |

---

## 4. Security Correction Specifications

### SEC-01 — Workflow Publish and Archive Role Restriction

**Priority:** P1  
**Finding:** `WorkflowDefinitionController` protects all endpoints with only `@PreAuthorize("hasAuthority('SCOPE_TENANT')")`. Any authenticated tenant employee can call `POST /api/workflows/{id}/publish` and `POST /api/workflows/{id}/archive`. The service layer (`WorkflowDefinitionService.validateAndPublish()`) performs no role check.  
**Source evidence:**
```java
// WorkflowDefinitionController.java
@RestController
@RequestMapping("/api/workflows")
@PreAuthorize("hasAuthority('SCOPE_TENANT')")  // ← applies to ALL endpoints including publish/archive
public class WorkflowDefinitionController { ... }
```
**Comment in source confirms intent to fix:** *"full RBAC guard layer will be added in Phase 7 when dashboards are wired"* — Phase 7 has been completed but the RBAC guard was not added.

**Expected behavior:**

| Operation | Minimum required authority |
|---|---|
| Create draft | Any `SCOPE_TENANT` user |
| Edit draft metadata | Creator, Dept Manager of owning dept, or Org Admin |
| Add phases/fields/conditions | Same as edit |
| Publish | `ROLE_TENANT_ORG_ADMIN` or permission `WORKFLOW_EXECUTE` with explicit publish grant (see open question OQ-01) |
| Archive | `ROLE_TENANT_ORG_ADMIN` |
| List / get | Any `SCOPE_TENANT` user |

**Proposed correction:**

Add `@PreAuthorize` at the method level on the publish and archive endpoints in `WorkflowDefinitionController`:

```
POST /api/workflows/{id}/publish
  → requires SCOPE_TENANT AND (ROLE_TENANT_ORG_ADMIN OR 'WORKFLOW_PUBLISH' permission)

POST /api/workflows/{id}/archive
  → requires SCOPE_TENANT AND ROLE_TENANT_ORG_ADMIN
```

The `WorkflowDefinitionService` should additionally validate the actor's role at the service level as a defense-in-depth measure, following the same pattern used in `RbacService.createCustomRole()`.

**Affected modules/classes:**
- `WorkflowDefinitionController` (api layer guard)
- `WorkflowDefinitionService` (service-level guard)

**API impact:** None to existing callers with the correct role. Callers without sufficient authority receive 403 instead of 200.

**Database impact:** None.

**Security implication:** Any employee currently able to modify production workflows. Fixing this enforces the product decision that workflow lifecycle is an administrative concern.

**Acceptance criteria:**
- Org Admin can publish a workflow definition.
- Dept Manager cannot publish a workflow definition — receives 403.
- Employee cannot publish a workflow definition — receives 403.
- Org Admin can archive a workflow definition.
- Employee cannot archive a workflow definition — receives 403.
- Publish and archive actions are recorded in the audit log with the correct actor role.

---

### SEC-02 — Attachment Scan Update: Scanner Authentication

**Priority:** P1  
**Finding:** `AttachmentController.updateScan()` requires `hasAuthority('ROLE_TENANT_ORG_ADMIN')`. An external virus scanner is not a tenant user and cannot hold this JWT. The integration path for real malware scanning is broken by design.  
**Source evidence:**
```java
// AttachmentController.java
@PostMapping("/api/attachments/{id}/scan")
@PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
public ResponseEntity<Attachment> updateScan(...) { ... }
```

**Expected behavior:** An external scanner must be able to report scan results without possessing a tenant user JWT. Two acceptable models are:

**Model A — Shared scanner secret (recommended for initial implementation):**
- A per-tenant or global scanner API key is configured in the application.
- The scanner sends `Authorization: Bearer <scanner-key>` to the scan update endpoint.
- The endpoint is on a separate path not protected by `SCOPE_TENANT`.
- The scanner key is verified against a configured value (env var or per-tenant record).

**Model B — Scoped machine-to-machine token:**
- A dedicated internal `SCOPE_SCANNER` JWT is issued to scanner services, granting only `ATTACHMENT_SCAN_UPDATE` permission.
- This requires a new platform-managed service account concept.

**Proposed correction (Model A):**

Introduce a new endpoint path: `POST /api/internal/attachments/{id}/scan`
- Protected by a shared secret header: `X-Scanner-Key: <configured-value>`.
- Key configured as `${flownexus.scanner.api-key}` environment variable.
- Tenant isolation maintained: tenant_id validated from the attachment record, not from client input.
- Original `ROLE_TENANT_ORG_ADMIN`-protected endpoint retained for manual override by Org Admin.

**Affected modules/classes:**
- `AttachmentController` (new endpoint)
- `AttachmentService` (extract scan update logic to shared method)
- `SecurityConfig` (permit new `/api/internal/**` path with custom filter)
- `application.yml` (new `flownexus.scanner.api-key` property)

**API impact:** New endpoint added; existing endpoint unchanged. This is additive.

**Database impact:** None.

**Security implication:** The shared scanner key must be rotatable without application restart. Store as environment variable, not in code.

**Acceptance criteria:**
- A request to `POST /api/internal/attachments/{id}/scan` with correct `X-Scanner-Key` succeeds.
- A request with wrong or missing key returns 401.
- A request where the attachment does not belong to the expected tenant is rejected.
- The existing `POST /api/attachments/{id}/scan` with Org Admin JWT continues to work for manual overrides.

**Open question (OQ-02):** Should the scanner key be global or per-tenant? See Section 20.

---

### SEC-03 — Password Reset: Read Token from URL Query Parameter

**Priority:** P1  
**Finding:** `SmtpPasswordResetEmailSender` constructs a URL `{resetUrlBase}?token={encodedToken}`. `LoginPage.tsx` RESET_PASSWORD view asks the user to paste the token manually from an `<input type="text">` field. Users who click the link in the email land on a form that ignores the URL parameter.  
**Source evidence:**
```tsx
// LoginPage.tsx — RESET_PASSWORD view
<input
  type="text"
  value={resetToken}
  onChange={(e) => setResetToken(e.target.value)}
  placeholder="Paste reset token"
  required
/>
```
```java
// SmtpPasswordResetEmailSender.java
String resetLink = resetUrlBase + separator + "token=" + encodedToken;
```

**Expected behavior:** When a user clicks the reset link in their email, the frontend reads the token from `?token=...` query parameter and pre-fills the form field (or submits automatically with a password-only prompt).

**Proposed correction:**

In `LoginPage.tsx`:
1. On mount (or when navigating to the reset password view), read `token` from `useSearchParams()`.
2. If `token` is present in the URL, pre-populate the token field and hide it from the user (or make it read-only).
3. The user only needs to enter their new password.
4. If `token` is absent from the URL, the form remains as-is with manual paste.

The backend API contract (`POST /api/auth/reset-password`) does not change.

**Affected modules/classes:** `LoginPage.tsx`

**API impact:** None.

**Database impact:** None.

**Acceptance criteria:**
- Clicking a reset link with `?token=xyz` pre-fills the token field.
- The password-only form is shown when a valid token is in the URL.
- Submitting the form with the URL-extracted token succeeds.
- If `?token=` is absent, the manual paste form is shown as before.

---

### SEC-04 — Password Reset: Revoke Prior Tokens on New Request

**Priority:** P1  
**Finding:** `AuthService.requestPasswordReset()` creates a new `PasswordResetToken` without checking for or revoking existing PENDING tokens for the same user. `PasswordResetTokenRepository` has only `findByTokenHash(String)` — no method to find by user identity.  
**Source evidence:**
```java
// AuthService.requestPasswordReset()
String rawToken = generateOpaqueToken();
passwordResetTokenRepository.save(new PasswordResetToken(
    UUID.randomUUID(),
    sha256(rawToken),
    org.getTenantId(),
    user.getId(),
    expiresAt,
    now
));
```
No revocation of prior tokens occurs here.

**Expected behavior:** When a new password reset is requested for a user, all prior PENDING tokens for that user must be revoked. At most one valid PENDING reset token exists per user at any time.

**Proposed correction:**

1. Add `List<PasswordResetToken> findByTenantIdAndUserIdAndUsedAtIsNull(UUID tenantId, UUID userId)` to `PasswordResetTokenRepository`.
2. In `AuthService.requestPasswordReset()`, before creating the new token:
   ```
   List<PasswordResetToken> existing = passwordResetTokenRepository
       .findByTenantIdAndUserIdAndUsedAtIsNull(tenantId, userId);
   existing.forEach(t -> t.markUsed(now));  // repurpose markUsed as "revoked"
   passwordResetTokenRepository.saveAll(existing);
   ```
   **Alternative:** Add a `revoke()` method to `PasswordResetToken` and a dedicated `revokedAt` column. This is cleaner but requires a migration. See OQ-03.
3. The existing `findByTokenHash` and `isValidAt` / `markUsed` methods are unchanged.

**Concurrency consideration:** If two simultaneous reset requests race, both create tokens, then both attempt to find and revoke prior tokens. The final state may have one or two valid tokens depending on race timing. This is acceptable because:
- The tokens expire in 1 hour.
- Both tokens can only be used once.
- The correct mitigation for a strict one-token policy under concurrency is a unique index on `(tenant_id, user_id)` with a partial index on `used_at IS NULL`. This requires a migration and is listed under OQ-03.

**Affected modules/classes:**
- `PasswordResetTokenRepository`
- `AuthService.requestPasswordReset()`
- `PasswordResetToken` domain class (optional `revoke()` method)

**API impact:** None — same `POST /api/auth/forgot-password` contract.

**Database impact:** One new query method; optionally a new column if `revoke()` is preferred over `markUsed()`. See OQ-03.

**Acceptance criteria:**
- Requesting a second password reset for the same user revokes the first token.
- The first token is no longer valid after the second request.
- Each reset token can only be used once regardless of issuance order.
- Requesting a reset for a non-existent user returns a generic success message (existing behavior preserved).

---

### SEC-05 — Role Assignment/Removal Must Bump tokenVersion

**Priority:** P2  
**Finding:** `IdentityUserService.replaceUserRoles()`, `clearUserRoles()`, and `assignRole()` modify role assignments without calling `user.bumpTokenVersion()`. Since JWT tokens embed role codes as a snapshot, an employee whose role is replaced retains old role-based access for up to 30 minutes (the access token TTL).  
**Source evidence:**
```java
// IdentityUserService.replaceUserRoles()
public void replaceUserRoles(UUID tenantId, UUID userId, List<String> roleCodes, ...) {
    userRoleRepository.deleteByTenantIdAndUserId(tenantId, userId);
    userRoleRepository.flush();
    for (String roleCode : roleCodes) {
        assignRole(tenantId, userId, roleCode, departmentId, grantedBy);
    }
    // ← no tokenVersion bump
}
```

**Permission resolution is already fresh per request** — `AuthService.resolvePermissions()` queries the database on every request. The gap is specifically in role **codes** embedded in the JWT claim `"roles"`, which are used by `@PreAuthorize` expressions like `hasAuthority('ROLE_TENANT_ORG_ADMIN')`.

**Expected behavior:** When a user's roles are changed in a security-relevant way, all existing JWTs for that user must be invalidated immediately.

**Security-relevant events requiring tokenVersion bump:**
- Role replacement (`replaceUserRoles`) — always security-relevant.
- Role clearance (`clearUserRoles`) when called outside of deactivation — bump is needed.
- Single role addition (`assignRole`) — typically additive, but grants new authority immediately via permission resolution. JWT role snapshot lags, but this is the lower-risk direction (user gains access faster than the stale JWT reflects, not retains stale access). **See OQ-04 for product decision.**

**Proposed correction:**

Add a `bumpTokenVersion(Instant now)` call in `IdentityUserService` on:
- `replaceUserRoles()`: Always bump, as this may remove elevated roles.
- `clearUserRoles()` when called standalone: Bump.
- `assignRole()` adding a privileged role: Optional — see OQ-04.

The `TenantUser.bumpTokenVersion(Instant now)` method already exists:
```java
// TenantUser.java — already implemented
public void bumpTokenVersion(Instant now) {
    this.tokenVersion += 1;
    this.updatedAt = now;
}
```

The service must fetch the user, bump, and save before returning.

**Note:** `clearUserRoles()` is called by `EmployeeLifecycleService.deactivate()`, which also calls `user.deactivate()` (which already bumps tokenVersion). The bump in `clearUserRoles()` is therefore a no-op for the deactivation path — it only matters for the standalone role-change path.

**Affected modules/classes:**
- `IdentityUserService` (`replaceUserRoles`, `clearUserRoles`, optionally `assignRole`)
- Callers that use `replaceUserRoles` as part of reactivation will also trigger a bump — this is correct.

**API impact:** None — same RBAC endpoints; side effect is session invalidation for affected user.

**Database impact:** `token_version` incremented for affected user.

**Acceptance criteria:**
- After `replaceUserRoles()`, the affected user's existing JWT is rejected on next request.
- The affected user must re-login to receive a JWT reflecting their new roles.
- Other users' sessions in the same tenant are unaffected.
- Deactivation path (which already bumps tokenVersion) behavior is unchanged.

---

## 5. Multi-Tenant Integrity Specifications

### DB-01 — `listByTenantId` Full Table Scan

**Priority:** P2  
**Finding:** `IdentityUserService.listByTenantId(UUID tenantId)` calls `userRepository.findAll()` (no SQL WHERE clause) and filters in the Java stream layer. This loads every `tenant_users` row from every tenant into the JPA context.  
**Source evidence:**
```java
// IdentityUserService.java
public List<TenantUser> listByTenantId(UUID tenantId) {
    return userRepository.findAll().stream()
            .filter(u -> u.getTenantId().equals(tenantId))
            .toList();
}
```
Callers: `DashboardService.getOrgAdminSummary()`, `DashboardService.getEmployeeSummary()` (via `listInstances`), `EmployeeLifecycleService.listByTenant()`.

**Expected behavior:** `SELECT * FROM tenant_users WHERE tenant_id = ?` — a single indexed query.

**Proposed correction:**

Add to `TenantUserRepository`:
```java
List<TenantUser> findAllByTenantId(UUID tenantId);
```
Replace the `findAll().stream().filter()` body in `IdentityUserService.listByTenantId()` with:
```java
return userRepository.findAllByTenantId(tenantId);
```
`idx_tenant_users_tenant_id` already exists in V1 migration — this query will be index-covered.

**Affected modules/classes:**
- `TenantUserRepository` (new method)
- `IdentityUserService.listByTenantId()` (one-line body change)

**API impact:** None — identical return type.

**Database impact:** None — existing index already covers this query.

**Note on isolation:** The existing filtering in Java does not create a security vulnerability (all results are filtered before being returned to the caller), but it is O(total users across all tenants) in memory and query cost. This is a performance and scalability issue, not a security issue.

**Acceptance criteria:**
- `GET /api/employees` and org-admin dashboard summary do not load users from other tenants into memory.
- Behavior is identical to the existing implementation — same records returned.
- Verifiable by confirming `findAllByTenantId` is called in test/trace.

### DB-02 — Cross-Tenant Foreign Key Composite Relationships

**Status of investigation:** Reviewed the following relationships.

| Relationship | Current DB constraint | Risk |
|---|---|---|
| `workflow_instances.tenant_id` → `organizations(tenant_id)` | FK to `organizations(tenant_id)` — correct | None |
| `workflow_tasks.instance_id` → `workflow_instances(id)` | FK CASCADE ON DELETE — no composite tenant check | App-layer: `requireInstance(tenantId, instanceId)` before task access |
| `workflow_tasks.tenant_id` → `organizations(tenant_id)` | FK — correct | None |
| `workflow_parallel_branches.instance_id` → `workflow_instances(id)` | FK CASCADE ON DELETE | App-layer: all repository calls include `tenantId` |
| `attachments.instance_id` → `workflow_instances(id)` | FK CASCADE ON DELETE | App-layer: `getInstance(tenantId, instanceId)` before access |
| `task_reassignment_history.task_id` → `workflow_tasks(id)` | FK CASCADE ON DELETE + `tenant_id NOT NULL` | App-layer enforced |
| `membership_history.user_id` → `tenant_users(id)` | FK + `tenant_id NOT NULL` | App-layer enforced |
| `tenant_user_roles.user_id` → `tenant_users(id)` | FK + `tenant_id NOT NULL` | App-layer enforced |

**Conclusion:** The application consistently passes `tenantId` to all repository methods that could otherwise permit cross-tenant access. Database-level composite foreign keys on `(tenant_id, instance_id)` etc. would provide an additional safety net but are not currently implemented and would require new migrations.

**Recommendation:** Composite FK constraints are ideal but not immediately required because application-layer isolation is consistent and tested. Prioritize the other findings first. This is tracked as a future hardening item.

**Priority:** P3 — Low risk given consistent app-layer enforcement; deferred to future hardening migration.

---

## 6. Organization Activation Specifications

### ACT-01 — Public Organization Admin Activation Endpoint

**Priority:** P1  
**Finding:** No `POST /api/public/*/activate` endpoint exists. `PlatformOrganizationService` has no service method to consume an activation token. The provisioning flow cannot complete.

The infrastructure is fully in place:
- `OrganizationActivationToken` entity with `isPendingAndValid()` and `markUsed()` ✅
- `OrganizationActivationTokenRepository.findByTokenHash(String)` ✅
- V12 migration schema ✅
- `sha256()` utility in `PlatformOrganizationService` ✅

**Complete lifecycle to implement:**

```
POST /api/public/organizations/activate
  { "token": "<raw43charBase64urlToken>", "password": "<newPassword>" }

1. sha256(token) → lookup in organization_activation_tokens by token_hash
2. Validate isPendingAndValid(now) — throws 400 if expired/used/revoked
3. Within a single transaction:
   a. Load Organization — must be PENDING_ACTIVATION
   b. Check no TenantUser already exists for normalizedEmail in this tenant
      (duplicate guard for concurrent or replayed requests)
   c. Create TenantUser:
        id = new UUID
        tenantId = token.tenantId
        organizationId = token.organizationId
        normalizedEmail = token.normalizedEmail
        passwordHash = bcrypt(password)
        displayName = token.displayName
        status = ACTIVE
        tokenVersion = 1
   d. Assign ROLE_TENANT_ORG_ADMIN to the new TenantUser
   e. Mark token as USED (token.markUsed(now))
   f. Activate organization (org.activate(now))
   g. Record audit event: ORGANIZATION_ACTIVATED (platform scope)
   g. Record audit event: TENANT_USER_CREATED (tenant scope)
4. Return { tenantId, organizationId, orgCode, adminEmail, activatedAt }
```

**Transaction boundary:** Steps 3a–3g must be a single `@Transactional` database transaction. Failure at any step must roll back all changes. The activation email (already sent in provisioning) is not re-sent here.

**Duplicate email handling:** Step 3b prevents creating a second account for the same email. If a user already exists for `normalizedEmail` in the tenant, return 409 Conflict.

**Concurrent activation handling:** Two simultaneous requests with the same valid token: the UNIQUE constraint on `token_hash` does not help here because `markUsed()` only updates the row. The correct guard is an optimistic check: after marking the token as USED and before creating the user, verify that `org.getStatus() == PENDING_ACTIVATION`. Since both steps are in the same transaction, the second concurrent request will find `org.status = ACTIVE` and throw a 409 conflict (or the application-layer duplicate email check catches it first).

**Rate limiting:** Use existing `LoginRateLimiter.checkIpAndIdentifier(clientIp, "ORG_ACTIVATE", tokenHash)` — same pattern as `checkAndRecord` in resend activation.

**Security requirements:**
- Raw token is never logged.
- Raw token is never stored.
- Super Admin cannot activate on behalf of the Organization Admin.
- If the token was revoked (by resend), the original token returns 400.
- If the organization is already ACTIVE, return 409.
- If the organization is SUSPENDED, return 409.

**API contract:**

```
POST /api/public/organizations/activate

No authentication required (public endpoint).

Request body:
{
  "token": "string — raw 43-char Base64URL activation token",
  "password": "string — plaintext password chosen by the new admin"
}

Validation:
  - token: required, non-blank
  - password: required, non-blank, minimum 10 characters (see OQ-05 for password policy)

Response 200 OK:
{
  "tenantId": "uuid",
  "organizationId": "uuid",
  "orgCode": "string",
  "adminEmail": "string",
  "activatedAt": "ISO-8601 timestamp"
}

Response 400 Bad Request:
  - Token expired, used, or revoked.
  - Password does not meet minimum requirements.
  - Validation errors.

Response 409 Conflict:
  - Organization is not in PENDING_ACTIVATION status.
  - Admin email already has an account in this tenant.

Response 429 Too Many Requests:
  - Rate limit exceeded.
```

**Add to `SecurityConfig.java` permitted paths:**
```java
"/api/public/organizations/activate"
```

**Affected modules/classes:**
- New: `PlatformOrganizationService.activateViaToken(ActivateOrganizationCommand cmd, String clientIp)`
- New: `PlatformController.activateOrganization(ActivateOrganizationRequest req, HttpServletRequest servletReq)`
- Modified: `SecurityConfig.java` permitted paths
- Existing (unchanged): `OrganizationActivationToken`, `OrganizationActivationTokenRepository`, `Organization.activate()`

**Service-layer module:** `platform` module. The `IdentityUserService.createUser()` and `IdentityUserService.assignRole()` from the `identity` module are called via the service interface (not via `identity.infrastructure` directly — preserving module boundaries per `ModuleBoundaryTest`).

**Database impact:** No new migration required. Uses existing `organization_activation_tokens`, `organizations`, `tenant_users`, `tenant_user_roles`, `audit_events` tables from V1, V9, V12.

### ACT-02 — Activation Frontend Page

**Priority:** P1  
**Finding:** `SmtpOrganizationActivationEmailSender` constructs the URL base from `${flownexus.mail.org-activation-url-base:https://app.flownexus.io/activate-organization}`. No matching route exists in `App.tsx`.

**Expected behavior:**
1. The designated Organization Admin receives an email containing `https://app.flownexus.io/activate-organization?token=<token>`.
2. Clicking the link opens the frontend at `/activate-organization` (or `/activate`).
3. The page reads `token` from the URL query parameter.
4. The page shows a password creation form.
5. On submit, calls `POST /api/public/organizations/activate` with `{ token, password }`.
6. On success, redirects to the tenant login page (`/login`) with the organization's `orgCode` pre-filled.
7. On error, displays an appropriate message (token expired, already used, etc.).

**Route to add in `App.tsx`:**
```tsx
<Route path="/activate-organization" element={<ActivateOrganizationPage />} />
```

**New page: `ActivateOrganizationPage.tsx`:**
- Reads `?token=` from URL on mount via `useSearchParams()`.
- If no token: displays "Invalid or expired activation link" immediately.
- Password field with show/hide toggle and minimum-length enforcement.
- Confirm password field.
- On success: shows confirmation message and "Sign in to your organization" link pointing to `/login`.
- On 400 (token expired/used): displays specific error "This activation link has expired. Please contact your platform administrator."
- On 409 (org already active): displays "Your organization has already been activated."
- Loading state during submission.

**New API client function in `client.ts`:**
```typescript
export function activateOrganization(token: string, password: string): Promise<ActivationResponse>
```

**Affected files:** `App.tsx`, new `ActivateOrganizationPage.tsx`, `client.ts`.

---

## 7. Workflow Reliability Specifications

### WF-01 — Workflow Graph Validation

**Priority:** P2  
**Finding:** `WorkflowDefinitionService.validateAndPublish()` performs only two checks:
1. `phases.isEmpty()` → reject
2. `phases.stream().anyMatch(p -> p.getNodeType() == NodeType.END)` → reject if absent

A workflow can be published with structural defects that cause runtime `IllegalStateException`, leaving instances permanently stuck in `IN_PROGRESS`.

**Source evidence:**
```java
// WorkflowDefinitionService.validateAndPublish()
if (phases.isEmpty()) { ... }
boolean hasEnd = phases.stream().anyMatch(p -> p.getNodeType() == NodeType.END);
if (!hasEnd) { ... }
// No further structural validation
```

**Workflow graph model (from NodeType enum and existing behavior):**

Permitted node types: `START`, `FORM`, `HUMAN_TASK`, `APPROVAL`, `CONDITION`, `PARALLEL_SPLIT`, `JOIN`, `END`.

The existing runtime assumes the graph is a **linear ordered sequence by `phaseOrder`** with `CONDITION` and `PARALLEL_SPLIT` as branching points. This is NOT a free-form DAG — `phaseOrder` determines traversal order.

**Required validations for `validateAndPublish()`:**

| Validation Rule | Error message |
|---|---|
| At least one phase exists | "Workflow must have at least one phase" |
| Exactly one `END` node | "Workflow must have exactly one END node" (note: current check is `anyMatch`, which allows multiple END nodes — clarify with OQ-06) |
| At most one `START` node | "Workflow may have at most one START node" |
| At most one `FORM` node | "Workflow may have at most one FORM node" (OQ-06) |
| Every `CONDITION` phase has at least one `WorkflowCondition` configured | "CONDITION phase '{name}' (phaseOrder {n}) has no condition expression configured" |
| Every `CONDITION` phase's `truePhaseId` and `falsePhaseId` reference valid phases in the same version | "CONDITION phase '{name}' references unknown branch target phase" |
| Every `PARALLEL_SPLIT` has at least one `HUMAN_TASK` or `APPROVAL` phase before the next `JOIN` | "PARALLEL_SPLIT phase '{name}' has no task phases before JOIN" |
| Every `PARALLEL_SPLIT` has a matching `JOIN` after it | "PARALLEL_SPLIT phase '{name}' has no matching JOIN phase" |
| At least one task-bearing node exists (HUMAN_TASK, APPROVAL, or PARALLEL_SPLIT) | "Workflow must contain at least one HUMAN_TASK, APPROVAL, or PARALLEL_SPLIT phase" |
| No `CONDITION` phase referenced as a direct sequential successor is simultaneously a branch target of another CONDITION | Structural warning (OQ-06) |

**Implementation approach:** Extract a `WorkflowGraphValidator` component in the `workflowdefinition/application` package. Validation is called from `validateAndPublish()` before the publish commit. Throw `IllegalArgumentException` (→ 400 Bad Request) listing all failures.

**Validation error response format:**
```json
{
  "error": "WORKFLOW_GRAPH_INVALID",
  "violations": [
    "CONDITION phase 'Review Amount' (phaseOrder 3) has no condition expression configured",
    "PARALLEL_SPLIT phase 'Multi-Dept Review' (phaseOrder 5) has no matching JOIN phase"
  ]
}
```

**Affected modules/classes:**
- `WorkflowDefinitionService.validateAndPublish()` (call new validator)
- New `WorkflowGraphValidator` in `workflowdefinition/application`

**API impact:** `POST /api/workflows/{id}/publish` can now return 400 with structured validation errors. Previously it returned 400 only for "no END node". This is a behavior extension, not a breaking change for well-formed graphs.

**Database impact:** None — validation is in-memory before writing.

**Acceptance criteria:** See Section 15.

---

### WF-02 — ConditionEvaluator Type Handling

**Priority:** P2  
**Finding:** `ConditionEvaluator.evaluate()` uses `default -> false` as the fallback for ordering operators (`>`, `<`, `>=`, `<=`) on string fields. Date fields stored as JSON text (`"2026-01-15"`) are classified as strings, so `amount > "2026-01-01"` silently evaluates to `false` and routes to the `false` branch.  
**Source evidence:**
```java
// ConditionEvaluator.java — string comparison branch
return switch (op) {
    case "==" -> lhsStr.equals(rhsStr);
    case "!=" -> !lhsStr.equals(rhsStr);
    default -> false;   // ← ordering on strings silently returns false
};
```

**Expected behavior:** The evaluator must handle five type categories:

| Type | Detection | Supported operators |
|---|---|---|
| Numeric (integer/decimal) | `fieldNode.isNumber()` and `isNumeric(rawRhs)` | `==`, `!=`, `>`, `<`, `>=`, `<=` |
| Boolean | `fieldNode.isBoolean()` and rhs in {"true","false"} | `==`, `!=` |
| ISO-8601 date string | `fieldNode.isTextual()` and value matches `yyyy-MM-dd` pattern | `==`, `!=`, `>`, `<`, `>=`, `<=` |
| Plain string | `fieldNode.isTextual()` and not a date | `==`, `!=` only |
| Null/missing | `fieldNode == null` or `fieldNode.isNull()` | returns `false` for all operators |

**Behavior for unsupported operator/type combinations:**
- **Option A — Throw at evaluation time:** throw `IllegalArgumentException("Unsupported operator '{op}' for field type '{type}' in expression: {expression}")` — instance creation fails and surfaces to the user.
- **Option B — Fail at publish time:** add expression validation to `WorkflowGraphValidator`.

**Recommended:** Option B (validate at publish time) with Option A as a runtime safety net. This prevents broken workflows from being published in the first place.

**ISO-8601 date parsing:** Use `java.time.LocalDate.parse(value)` with `DateTimeFormatter.ISO_LOCAL_DATE` (format `yyyy-MM-dd`). Comparison uses `LocalDate.compareTo()`. The RHS literal must also be a valid ISO-8601 date.

**Proposed correction summary:**

1. Add ISO-8601 date detection: if `fieldNode.isTextual()` and value matches `yyyy-MM-dd`, treat as date.
2. For dates: parse both LHS and RHS as `LocalDate`; use `compareTo()` for ordering operators.
3. For strings with ordering operators: throw `IllegalArgumentException`, do not silently return false.
4. Add `validate(String expression)` method to `ConditionEvaluator` returning a list of errors — called by `WorkflowGraphValidator`.

**Affected modules/classes:**
- `ConditionEvaluator.java` (application layer, `workflowruntime` module)
- `WorkflowGraphValidator` (new, `workflowdefinition` module) — calls `conditionEvaluator.validate()`

**Note on cross-module access:** `WorkflowGraphValidator` in `workflowdefinition` calling `ConditionEvaluator` in `workflowruntime` would violate the ArchUnit module boundary rule. **Solution:** Extract the expression validation logic from `ConditionEvaluator` into a shared utility class in `sharedkernel` or duplicate the syntax-validation logic in a `WorkflowConditionValidator` within `workflowdefinition`. This requires a decision — see OQ-07.

**API impact:** `POST /api/workflows/{id}/publish` may return 400 for previously accepted invalid expressions.

**Database impact:** None.

---

### WF-03 — PARALLEL_SPLIT Branch Discovery

**Priority:** P2  
**Finding:** `WorkflowRuntimeService.enterPhase()` PARALLEL_SPLIT case discovers branch phases by iterating the phase list sequentially, collecting all `HUMAN_TASK` and `APPROVAL` phases between the SPLIT and the next JOIN. This assumes a strict sequential structure.  
**Source evidence (WorkflowRuntimeService.java, enterPhase PARALLEL_SPLIT case):**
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

The `WorkflowParallelBranch` entity already has `targetPhaseId` column which stores the phase ID for each branch at runtime. The problem is in the **discovery** step at `enterPhase()` time — the branches are discovered by sequential scan instead of being explicitly defined on the phase.

**Two viable approaches:**

**Approach A — Runtime-only fix (simpler, no migration):**  
Add a validation step to `WorkflowGraphValidator` that verifies the sequential structure is correct before publishing. The runtime scan remains unchanged but is now validated to be correct.

**Approach B — Explicit phase-level branch metadata (adds a column to `workflow_phases`, requires migration):**  
Add `parent_split_phase_id UUID` to `workflow_phases`. Each branch phase records its owning split phase. The runtime uses this column instead of sequential scan.

**Recommendation:** Approach A for the immediate fix (Phase 5.3 scope); Approach B as a future migration (Phase 5.4+). Approach A is non-breaking and covers current use cases. See OQ-08.

**Validation rules to add (Approach A):**
1. Between each PARALLEL_SPLIT and its matching JOIN, there must be at least one HUMAN_TASK or APPROVAL phase.
2. No CONDITION, PARALLEL_SPLIT, or non-task phases may appear between a SPLIT and its JOIN (they would be misidentified as branches).
3. If a CONDITION phase exists adjacent to a PARALLEL_SPLIT, the graph is flagged as "complex topology — explicit parent split mapping required."

**Affected modules/classes:**
- `WorkflowGraphValidator` (new validation rules)
- `WorkflowRuntimeService.enterPhase()` (unchanged in Approach A)
- `WorkflowPhase` domain + V13 migration (Approach B only)

---

### WF-04 — Stuck Workflow Recovery

**Priority:** P2  
**Context:** Arising from WF-01 and WF-02 — if a structurally broken workflow is published (pre-correction) and an instance is submitted, the runtime may throw `IllegalStateException` during `enterPhase()`. The instance remains IN_PROGRESS with no active task.

**Expected recovery behavior:**
- Org Admin can call `POST /api/instances/{id}/cancel` with category `WORKFLOW_STRUCTURAL_ERROR` and explanation.
- The cancel endpoint already supports IN_PROGRESS cancellation (`WorkflowRuntimeController`).
- No new endpoint is required.

**Documentation:** Add to operational runbook: "Detecting and cancelling stuck workflow instances."

**Detection indicator:** An IN_PROGRESS instance with no open tasks (all tasks COMPLETED/CANCELLED/REJECTED) and no terminal status. This is queryable:
```sql
SELECT i.id FROM workflow_instances i
WHERE i.status = 'IN_PROGRESS'
  AND NOT EXISTS (
    SELECT 1 FROM workflow_tasks t
    WHERE t.instance_id = i.id AND t.status IN ('QUEUED','CLAIMED')
  );
```

**Proposed addition:** Add a `GET /api/instances/stuck` endpoint restricted to `ROLE_TENANT_ORG_ADMIN` that returns IN_PROGRESS instances with no open tasks.

**Affected modules/classes:**
- `WorkflowRuntimeController` (new endpoint)
- `WorkflowRuntimeService` (new query method)
- `WorkflowInstanceRepository` (new custom JPQL query)

**Priority:** P3 — only needed if WF-01/WF-02 fix is not deployed and broken graphs already exist.

---

## 8. Background Processing Specifications

**Current state:** No `@EnableScheduling`, no `@Scheduled` methods, no message listeners, no cron configuration. All the following operations require external triggers or are absent entirely.

**Architecture decision required (OQ-09):** Whether to use Spring's `@Scheduled` (simpler, single-JVM, relies on `ShedLock` or similar for multi-instance safety) or an external scheduler (Kubernetes CronJob, Quartz, etc.). This specification assumes Spring Scheduler + ShedLock as the default for a single-instance deployment.

---

### BG-01 — Outbox Event Processor

**Priority:** P2

**Current state:** `NotificationService.dispatchPendingOutbox(UUID tenantId)` exists but requires a tenantId argument and is only exposed via an Org Admin REST endpoint. There is no cross-tenant polling. `OutboxEventRepository` only has `findAllByTenantIdAndStatusOrderByCreatedAtAsc(tenantId, status)` — no cross-tenant query.

**Expected behavior:**

A scheduler polls for PENDING outbox events across all tenants, dispatches them, and updates their status. Failed events are retried with a backoff policy. Events exceeding the retry limit are marked with a terminal FAILED status.

**Required changes:**

1. **Add a cross-tenant outbox query** to `OutboxEventRepository`:
   ```java
   List<OutboxEvent> findByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(
       OutboxStatus status, Instant before, Pageable pageable);
   ```
   This returns a bounded page of PENDING events oldest-first.

2. **Add a `retryCount` and `nextRetryAt` field** to `OutboxEvent` entity and schema (requires a migration). Alternatively, use a simple `attempt_count` integer column.

3. **Add `OutboxProcessor` service** in the `notifications` module:
   ```
   @Scheduled(fixedDelay = 30000) // 30 seconds
   processOutboxBatch():
     - Fetch up to 50 PENDING events where nextRetryAt <= now
     - For each event: dispatch by eventType
     - On success: markPublished()
     - On failure: increment retryCount; if retryCount < maxRetries: set nextRetryAt = now + backoff; else: markFailed()
   ```

4. **Dispatch routing:** A `OutboxDispatchRouter` maps `eventType` to a handler. Initial handlers:
   - `ORGANIZATION_ACTIVATION_EMAIL_QUEUED` → `OrganizationActivationEmailSender.sendActivationEmail(...)` (data loaded from organization record)
   - `TASK_QUEUED` → notification to department/role queue (future)
   - `INSTANCE_COMPLETED` / `INSTANCE_REJECTED` / `INSTANCE_CANCELLED` → already handled synchronously in `notifyUser()`; outbox entries for these are informational

5. **Multi-instance safety (OQ-09):** Use ShedLock or a `SELECT ... FOR UPDATE SKIP LOCKED` query to prevent double processing.

**Retry policy:**
- Max retries: 3
- Backoff: 5 min, 15 min, 60 min
- After 3 failures: `status = FAILED`, log at ERROR level with `correlationId`

**Idempotency:** Activation emails — the activation token is single-use. If the email is re-sent for an already-USED token, the activation link will be invalid but causes no data corruption. For notification events, re-delivery creates a duplicate in-app notification — acceptable until idempotency keys are added.

**Affected modules/classes:**
- `OutboxEventRepository` (new query methods)
- `OutboxEvent` (new `retryCount`, `nextRetryAt` fields — requires migration)
- New `OutboxProcessor` in `notifications/application`
- `FlowNexusApplication.java` (add `@EnableScheduling`)
- `application.yml` (new scheduler config properties)

---

### BG-02 — SLA Evaluation Scheduler

**Priority:** P2

**Current state:** `SlaService.evaluateSlaAt(UUID tenantId, Instant atTime)` exists and is correct. It is only callable via `POST /api/sla/evaluate` (Org Admin, per-tenant). No cross-tenant scheduler exists.

**Expected behavior:**

A scheduler runs every N minutes, iterates over all ACTIVE organizations, and calls `evaluateSlaAt(tenantId, Instant.now())` for each tenant that has an SLA policy.

**Required changes:**

1. Add `SlaPolicyRepository.findAllTenantIdsWithActivePolicy()` returning `List<UUID>` of tenant IDs that have configured SLA policies.

2. Add `SlaScheduler` service in `sla/application`:
   ```
   @Scheduled(fixedDelay = 300000) // 5 minutes
   evaluateAllTenants():
     List<UUID> tenants = slaPolicyRepository.findAllTenantIdsWithActivePolicy()
     for (UUID tenantId : tenants):
       slaService.evaluateSlaAt(tenantId, Instant.now())
   ```

3. Each evaluation is in its own transaction (avoid a single transaction spanning all tenants).

**Multi-instance safety:** Use ShedLock on `evaluateAllTenants()`.

**Affected modules/classes:**
- `SlaPolicyRepository` (new query)
- New `SlaScheduler` in `sla/application`
- `FlowNexusApplication.java` (`@EnableScheduling`)

---

### BG-03 — Token and Record Cleanup Scheduler

**Priority:** P2

**Current state:** `revoked_tokens`, `refresh_tokens`, and `password_reset_tokens` have `expires_at` columns but no purge mechanism. All records accumulate indefinitely.

**Expected behavior:** A nightly scheduler deletes expired records. The cutoff should be `expires_at < NOW() - 7_DAYS` (a grace period ensures records used for forensic audit purposes within recent hours are retained).

**Required changes:**

1. Add delete-by-expiry methods to each repository:
   - `RevokedTokenRepository.deleteByExpiresAtBefore(Instant cutoff)`
   - `RefreshTokenRepository.deleteByExpiresAtBeforeAndRevokedAtIsNotNull(Instant cutoff)` (only delete already-revoked tokens)
   - `PasswordResetTokenRepository.deleteByExpiresAtBefore(Instant cutoff)`

2. Add `TokenCleanupScheduler` service in `identity/application`:
   ```
   @Scheduled(cron = "0 3 * * *")  // 3 AM daily
   cleanExpiredTokens():
     Instant cutoff = Instant.now().minus(7, DAYS)
     revokedTokenRepository.deleteByExpiresAtBefore(cutoff)
     refreshTokenRepository.deleteByExpiresAtBeforeAndRevokedAtIsNotNull(cutoff)
     passwordResetTokenRepository.deleteByExpiresAtBefore(cutoff)
     log.info("Token cleanup complete")
   ```

**Multi-instance safety:** ShedLock.

**Affected modules/classes:**
- `RevokedTokenRepository`, `RefreshTokenRepository`, `PasswordResetTokenRepository` (new delete methods)
- New `TokenCleanupScheduler` in `identity/application`

---

## 9. Attachment Security Specifications

### ATT-01 — Real Object Storage Integration

**Priority:** P1

**Current state:** `AttachmentService.registerAttachment()` generates an `opaqueStorageKey` string but never writes file bytes. `AttachmentController.download()` returns a JSON authorization response, not a byte stream. No bytes are stored or served.

**Source evidence:**
```java
// AttachmentService.registerAttachment()
String opaqueStorageKey = "tenants/" + tenantId + "/instances/" + instanceId + "/" + UUID.randomUUID();
Attachment attachment = new Attachment(..., opaqueStorageKey);  // key saved in DB
return attachmentRepo.save(attachment);  // ← no byte upload
```

**Expected behavior (storage integration):**

The `storageKey` follows an S3-compatible path pattern: `tenants/{tenantId}/instances/{instanceId}/{uuid}`. The integration point is:

1. **Upload flow:**
   - `POST /api/instances/{instanceId}/attachments` registers metadata and returns a **pre-signed upload URL** (or a storage key the client uses to upload directly to the object store).
   - The external storage completes the upload; on completion, it calls the scan webhook.

2. **Download flow:**
   - `GET /api/attachments/{id}/signed-url` generates a pre-signed download URL from the object store (replacing the current HMAC URL).
   - The object store pre-signs using its own credentials; the application never streams file bytes.

**Architecture change:** The current `AttachmentController.download()` endpoint that returns `{"status":"AUTHORIZED_STREAM_READY"}` is replaced by a redirect or a pre-signed URL to the object store.

**Required new abstraction:**

```java
// New interface in attachments/application
public interface ObjectStoragePort {
    PresignedUrl generateUploadUrl(String storageKey, String contentType, long maxBytes, Duration ttl);
    PresignedUrl generateDownloadUrl(String storageKey, Duration ttl);
    void delete(String storageKey);
}
```

Implementations: `S3ObjectStorageAdapter`, `LocalFileSystemObjectStorageAdapter` (for dev/test).

**Affected modules/classes:**
- New `ObjectStoragePort` interface in `attachments/application`
- New `S3ObjectStorageAdapter` in `attachments/infrastructure`
- New `LocalFileSystemObjectStorageAdapter` in `attachments/infrastructure` (dev/test)
- `AttachmentController` — upload endpoint returns pre-signed URL; download endpoint returns object-store pre-signed URL
- `AttachmentService` — calls `ObjectStoragePort`
- `application.yml` — new `flownexus.storage.*` configuration section

**Configuration properties:**
```yaml
flownexus:
  storage:
    provider: s3        # s3 | local | none
    bucket: flownexus-attachments-prod
    region: ap-south-1
    # Credentials via AWS SDK default credential chain (IAM role / env vars)
    presigned-upload-ttl-minutes: 15
    presigned-download-ttl-minutes: 5
```

**OQ-10:** Which object storage provider? S3, GCS, Azure Blob, or local filesystem? See Section 20.

### ATT-02 — Attachment Signing Secret Separation

**Priority:** P3  
**Finding:** `AttachmentService` reads `${flownexus.jwt.secret:...}` for HMAC signing. This reuses the JWT secret for a different purpose and uses a different fallback string.  
**Source evidence:**
```java
// AttachmentService.java
@Value("${flownexus.jwt.secret:default-dev-secret-change-me-32bytes-minimum}") String secret
```

**Expected behavior:** Use a dedicated config key: `${flownexus.attachment.signing-secret}`.

**Note:** If ATT-01 is implemented (object store pre-signed URLs), the HMAC signing in `AttachmentService` is no longer needed and ATT-02 becomes moot. Address ATT-02 only if HMAC signing is retained.

---

## 10. Production Infrastructure Specifications

### INF-01 — CORS Configuration

**Priority:** P1  
**Finding:** `SecurityConfig.java` has no `cors()` configuration. The Vite dev proxy is a development-only artifact.  
**Source evidence:** `SecurityConfig.java` — no `CorsConfigurationSource` bean, no `cors()` call in `HttpSecurity`.

**Expected behavior:**

A `CorsConfigurationSource` bean registers allowed origins from configuration. Wildcard `*` origins must not be used with credentialed requests.

**Proposed configuration:**

```yaml
# application.yml
flownexus:
  security:
    cors:
      allowed-origins: ${FLOW_NEXUS_CORS_ORIGINS:http://localhost:5173}
      allowed-methods: GET,POST,PUT,PATCH,DELETE,OPTIONS
      allowed-headers: "*"
      allow-credentials: true
      max-age-seconds: 3600
```

**`SecurityConfig` change:**

```java
@Bean
public CorsConfigurationSource corsConfigurationSource(
        @Value("${flownexus.security.cors.allowed-origins}") String allowedOriginsRaw
) {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(List.of(allowedOriginsRaw.split(",")));
    config.setAllowedMethods(List.of("GET","POST","PUT","PATCH","DELETE","OPTIONS"));
    config.setAllowedHeaders(List.of("*"));
    config.setAllowCredentials(true);
    config.setMaxAge(3600L);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", config);
    return source;
}
```

And in `securityFilterChain`:
```java
.cors(cors -> cors.configurationSource(corsConfigurationSource(...)))
```

**`.env.example` addition:**
```
FLOW_NEXUS_CORS_ORIGINS=https://app.flownexus.io
```

**Affected modules/classes:** `SecurityConfig.java`, `application.yml`, `.env.example`

**Acceptance criteria:**
- Preflight `OPTIONS` request from the configured origin receives 200 with correct CORS headers.
- Request from an unlisted origin receives 403.
- `Access-Control-Allow-Credentials: true` is included.
- Wildcard `*` is never used as allowed origin when credentials are permitted.

---

### INF-02 — Distributed Rate Limiting

**Priority:** P2  
**Finding:** `LoginRateLimiter` uses `ConcurrentHashMap` — single-JVM only.

**Expected behavior for multi-instance deployment:** Rate limit state must be shared across all application instances. The correct solution is a Redis-backed sliding window counter, using Spring Data Redis (via `spring-boot-starter-data-redis`).

**OQ-09** must be resolved before this is specified in detail — if the deployment target is single-instance initially, the existing `LoginRateLimiter` is adequate.

**Interface design:** `LoginRateLimiter` should be refactored to an interface with two implementations:
- `InMemoryLoginRateLimiter` (existing, `@Profile("!distributed")`)
- `RedisLoginRateLimiter` (new, `@Profile("distributed")`)

This requires no functional API changes.

**Affected modules/classes:** `LoginRateLimiter` (extract interface), new `RedisLoginRateLimiter`

---

### INF-03 — Trusted Proxy Configuration

**Priority:** P2  
**Finding:** `AuthController.extractClientIp()` reads `X-Forwarded-For`:
```java
String forwarded = req.getHeader("X-Forwarded-For");
if (forwarded != null && !forwarded.isBlank()) {
    return forwarded.split(",")[0].trim();
}
return req.getRemoteAddr();
```
In a deployment behind a load balancer, `X-Forwarded-For` can be spoofed by clients unless the load balancer is configured as a trusted proxy.

**Expected behavior:** Configure Spring's `ForwardedHeaderFilter` or `server.forward-headers-strategy` to trust only the configured proxy network.

**Add to `application.yml`:**
```yaml
server:
  forward-headers-strategy: ${FLOW_NEXUS_FORWARD_HEADERS_STRATEGY:native}
```

This is a one-line configuration change with no code impact.

---

### INF-04 — Observability

**Priority:** P3  
**Current state:** Correlation IDs via MDC, structured error responses with `correlationId`. No distributed tracing, no metrics export.

**Minimum additions for production observability:**
1. `spring-boot-actuator` with Micrometer — already on classpath via `spring-boot-starter-actuator` (verify: `GET /actuator/health` exists, so actuator is present).
2. Add `management.endpoints.web.exposure.include: health,info,metrics,prometheus` to expose metrics.
3. Prometheus scrape endpoint at `/actuator/prometheus` — no code changes.
4. Distributed tracing: Micrometer Tracing + Brave or OpenTelemetry. Add `spring-boot-starter-actuator` and a tracing bridge. Requires a new Maven dependency — see OQ-11.

---

## 11. Frontend Integration Specifications

### FE-01 — Organization Activation Page (see ACT-02)

Covered in Section 6, ACT-02. Summary: new `ActivateOrganizationPage.tsx`, new `/activate-organization` route, reads token from URL query parameter.

### FE-02 — Password Reset URL Token Extraction (see SEC-03)

Covered in Section 4, SEC-03. Summary: `LoginPage.tsx` RESET_PASSWORD view reads `?token=` from URL via `useSearchParams()`.

### FE-03 — Platform Organization Management

**Priority:** P1 (required for provisioning workflow to be usable)

**Expected pages and routes:**

| Route | Page | Description |
|---|---|---|
| `/platform/organizations` | `PlatformOrganizationListPage` | Search/filter/paginate organizations |
| `/platform/organizations/new` | `PlatformCreateOrganizationPage` | Wizard: name, admin email/display name, metadata |
| `/platform/organizations/:id` | `PlatformOrganizationDetailPage` | View org detail, activation status, resend activation |

**API calls:** Already implemented endpoints — `GET /api/platform/organizations`, `POST /api/platform/organizations`, `GET /api/platform/organizations/{id}`, `PATCH /api/platform/organizations/{id}`, `POST /api/platform/organizations/{tenantId}/resend-activation`.

**Route guards:** `SCOPE_PLATFORM` + `ROLE_PLATFORM_SUPER_ADMIN` — same as existing `/platform/dashboard`.

### FE-04 — Employee Management (Org Admin)

**Priority:** P1

**Expected pages:**

| Route | Page | Description |
|---|---|---|
| `/dashboard/employees` | `EmployeeListPage` | List all employees; deactivate |
| `/dashboard/employees/invite` | `InviteEmployeePage` | Invite by email, department, team, role |
| `/dashboard/employees/:id` | `EmployeeDetailPage` | View employee details, membership history |

**API calls:** `GET /api/employees`, `POST /api/departments/{deptId}/invitations`, `POST /api/employees/{id}/deactivate`, `POST /api/employees/{id}/reactivate`.

### FE-05 — Workflow Authoring (Org Admin)

**Priority:** P2

**Expected pages:**

| Route | Page | Description |
|---|---|---|
| `/dashboard/workflows` | `WorkflowDefinitionListPage` | List workflow definitions |
| `/dashboard/workflows/new` | `CreateWorkflowPage` | Create draft workflow |
| `/dashboard/workflows/:id/edit` | `WorkflowEditorPage` | Phase editor, form field editor, condition editor |

### FE-06 — Support Access Session Management (Org Admin)

**Priority:** P2

**Expected page:** `/dashboard/support-access` — list active support sessions, approve/revoke normal-access requests.

**API calls:** `GET /api/support-access`, `POST /api/support-access/{id}/approve`, `POST /api/support-access/{id}/revoke`.

### FE-07 — Workflow History Timeline

**Priority:** P3

**Expected view:** Timeline component on workflow instance detail page, rendering entries from `GET /api/instances/{id}/history`.

### FE-08 — `SuperAdminSummary` Type Update

**Priority:** P3

Add `pendingActivationOrganizations: number` to the `SuperAdminSummary` interface in `client.ts`. The backend `DashboardService.getSuperAdminSummary()` already returns this field. Display on `SuperAdminDashboard.tsx` summary cards.

---

## 12. API Contract Changes

| Change | Endpoint | Type | Breaking? |
|---|---|---|---|
| ACT-01 | `POST /api/public/organizations/activate` | New endpoint | No |
| SEC-01 | `POST /api/workflows/{id}/publish` | Returns 403 for employees | Breaking for non-Org-Admin callers |
| SEC-01 | `POST /api/workflows/{id}/archive` | Returns 403 for employees | Breaking for non-Org-Admin callers |
| SEC-02 | New `POST /api/internal/attachments/{id}/scan` | New endpoint (scanner only) | No |
| SEC-02 | `POST /api/attachments/{id}/scan` | Unchanged | No |
| INF-01 | All endpoints | Add CORS headers to responses | No (additive) |
| BG-01 | `OutboxEvent` entity | New `retryCount`/`nextRetryAt` fields in JSON response | Minor (additive fields) |
| ATT-01 | `POST /api/instances/{instanceId}/attachments` | Returns pre-signed upload URL instead of just metadata | Breaking change to response shape |
| ATT-01 | `GET /api/attachments/{id}/download` | Returns object-store pre-signed URL or redirect | Breaking change to response |
| WF-01 | `POST /api/workflows/{id}/publish` | May now return structured 400 with violation list | Breaking for callers that parse 400 messages |

**Breaking changes requiring client coordination:**
- SEC-01: Any code calling publish/archive without Org Admin authority will receive 403.
- ATT-01: The upload and download API shapes change. Requires frontend and any API consumers to update.
- WF-01: The 400 error format for publish validation changes from a single message to a structured violations list.

---

## 13. Database and Migration Impact Assessment

| Correction | Migration required | Type | Breaking? |
|---|---|---|---|
| SEC-04 | No new migration; new repository query method only | Query addition | No |
| SEC-05 | No migration; `token_version` column already exists | Code only | No |
| ACT-01 | No migration; all schema in V12 | Code only | No |
| DB-01 | No migration; `idx_tenant_users_tenant_id` already exists in V1 | Code only | No |
| BG-01 | New V13 migration: add `retry_count INT NOT NULL DEFAULT 0` and `next_retry_at TIMESTAMP WITH TIME ZONE` to `outbox_events` | Additive migration | No |
| BG-03 | No migration; uses existing `expires_at` columns | Code only | No |
| ATT-01 | No migration needed if `storage_key` column is reused | Code only | No |
| WF-03 Approach B | New V14 migration: add `parent_split_phase_id UUID REFERENCES workflow_phases(id)` to `workflow_phases` | Additive, nullable column | No |
| INF-01 | No migration | Config only | No |

**Migration rules:**
- All migrations are additive (no DROP, no NOT NULL on new column without default).
- Do not modify V1–V12.
- V13 and V14 must be placed in `src/main/resources/db/migration/` to be compatible with both H2 (test) and PostgreSQL.
- V13 `outbox_events` changes: add `retry_count INT NOT NULL DEFAULT 0` and `next_retry_at TIMESTAMP WITH TIME ZONE NULL`. Both are nullable or have defaults — no data migration needed.

---

## 14. Acceptance Criteria

### AC-SEC-01 (Workflow Authorization)
- [ ] `POST /api/workflows/{id}/publish` with `ROLE_TENANT_EMPLOYEE` JWT → 403
- [ ] `POST /api/workflows/{id}/publish` with `ROLE_TENANT_DEPT_MANAGER` JWT → 403
- [ ] `POST /api/workflows/{id}/publish` with `ROLE_TENANT_ORG_ADMIN` JWT → 200
- [ ] `POST /api/workflows/{id}/archive` with `ROLE_TENANT_EMPLOYEE` JWT → 403
- [ ] Audit log contains `WORKFLOW_PUBLISHED` event with correct actor and role
- [ ] `ModuleBoundaryTest` continues to pass

### AC-SEC-02 (Scanner Endpoint)
- [ ] `POST /api/internal/attachments/{id}/scan` with correct `X-Scanner-Key` → 200
- [ ] `POST /api/internal/attachments/{id}/scan` with wrong key → 401
- [ ] Attachment belonging to a different tenant is rejected (404)
- [ ] `POST /api/attachments/{id}/scan` with Org Admin JWT continues to work
- [ ] Scanner key is read from environment variable only

### AC-SEC-03 (Password Reset URL)
- [ ] Navigating to `/login?token=abc123` auto-populates the reset token field
- [ ] Form shows only the new password field (no manual token input)
- [ ] Submitting with the URL token succeeds
- [ ] Navigating without `?token=` shows the manual form as before

### AC-SEC-04 (Reset Token Revocation)
- [ ] Requesting a second reset for the same user invalidates the first token
- [ ] Using the first token after a second request returns 400
- [ ] The second token works as expected

### AC-SEC-05 (Role Change Token Invalidation)
- [ ] After `replaceUserRoles()`, existing JWT for affected user is rejected (401)
- [ ] Other users' JWTs in the same tenant are unaffected
- [ ] After re-login, new JWT reflects updated roles
- [ ] Deactivation path behavior unchanged

### AC-ACT-01 (Organization Activation)
- [ ] Valid token + valid password → org status becomes ACTIVE
- [ ] TenantUser is created with correct email, displayName, tenantId, organizationId
- [ ] TenantUser has `ROLE_TENANT_ORG_ADMIN` assigned
- [ ] Token status becomes USED
- [ ] Org `activatedAt` is populated
- [ ] Attempting to activate again returns 409
- [ ] Expired token returns 400
- [ ] Revoked token returns 400
- [ ] USED token returns 400
- [ ] Concurrent activation: exactly one succeeds
- [ ] Audit event `ORGANIZATION_ACTIVATED` recorded

### AC-DB-01 (listByTenantId performance)
- [ ] `IdentityUserService.listByTenantId()` issues exactly one `SELECT` with `WHERE tenant_id = ?`
- [ ] No cross-tenant users are loaded into memory
- [ ] Return value is identical to previous behavior

### AC-WF-01 (Graph validation)
- [ ] Publishing with no END node → 400 with specific message
- [ ] Publishing with CONDITION phase and no WorkflowCondition → 400 with specific message
- [ ] Publishing with CONDITION phase and invalid truePhaseId → 400
- [ ] Publishing with PARALLEL_SPLIT and no tasks before JOIN → 400
- [ ] Publishing with PARALLEL_SPLIT and no JOIN → 400
- [ ] Valid workflow publishes successfully
- [ ] Error response includes all violations, not just the first

### AC-WF-02 (ConditionEvaluator)
- [ ] `amount > 1000` with `{"amount": 2000}` → true
- [ ] `startDate > "2026-01-01"` with `{"startDate": "2026-06-15"}` → true
- [ ] `startDate > "2026-01-01"` with `{"startDate": "2025-12-31"}` → false
- [ ] `name == 'Alice'` with `{"name": "Alice"}` → true
- [ ] `name > 'Alice'` with `{"name": "Bob"}` → throws `IllegalArgumentException`
- [ ] Missing field → false (existing behavior preserved)
- [ ] Null field value → false (existing behavior preserved)
- [ ] Invalid ISO-8601 date in expression → `IllegalArgumentException` at publish validation time

### AC-INF-01 (CORS)
- [ ] Preflight from configured origin → 200 with `Access-Control-Allow-Origin`
- [ ] Preflight from unlisted origin → 403 or no CORS headers
- [ ] `Access-Control-Allow-Credentials: true` present for configured origins
- [ ] No wildcard `*` in `Access-Control-Allow-Origin` when credentials are permitted

---

## 15. Positive and Negative Test Cases

### T-SEC-01: Workflow Publish Authorization

**Positive:**
- P1: Org Admin creates draft workflow, adds phases, publishes → 200
- P2: Org Admin with custom role having `WORKFLOW_EXECUTE` can publish (see OQ-01)

**Negative:**
- N1: Employee `GET /api/workflows` → 200 (list allowed)
- N2: Employee `POST /api/workflows` → 200 (create draft allowed)
- N3: Employee `POST /api/workflows/{id}/publish` → 403
- N4: Employee `POST /api/workflows/{id}/archive` → 403
- N5: Dept Manager `POST /api/workflows/{id}/publish` → 403
- N6: Platform Super Admin `POST /api/workflows/{id}/publish` → 403 (scope mismatch)

### T-ACT-01: Organization Activation

**Positive:**
- P1: Valid token, valid password → 200, org ACTIVE, user created with ORG_ADMIN role
- P2: Response contains `tenantId`, `orgCode`, `adminEmail`, `activatedAt`
- P3: Org Admin can immediately log in after activation

**Negative:**
- N1: Expired token (expiresAt in past) → 400
- N2: USED token → 400
- N3: REVOKED token (from resend) → 400
- N4: Valid token, blank password → 400
- N5: Valid token, password too short → 400 (see OQ-05)
- N6: Org already ACTIVE → 409
- N7: Duplicate email (account exists for email in tenant) → 409
- N8: No token in request → 400
- N9: Garbage token (hash not found) → 400

### T-WF-02: ConditionEvaluator

**Positive:**
- P1: `amount == 500` with `{"amount": 500}` → true (numeric equality)
- P2: `amount >= 100` with `{"amount": 100}` → true (numeric GTE)
- P3: `dueDate > "2026-01-01"` with `{"dueDate": "2026-06-01"}` → true (date GT)
- P4: `dueDate <= "2026-01-01"` with `{"dueDate": "2026-01-01"}` → true (date LTE)
- P5: `approved == true` with `{"approved": true}` → true (boolean)
- P6: `category == 'URGENT'` with `{"category": "URGENT"}` → true (string equality)

**Negative:**
- N1: `category > 'ALPHA'` → throws `IllegalArgumentException` (string ordering)
- N2: `notPresent > 100` → false (missing field)
- N3: `amount > abc` → throws `IllegalArgumentException` (non-numeric RHS with numeric field)
- N4: `dueDate > "not-a-date"` → throws at publish validation time
- N5: Empty expression `""` → false (existing behavior)
- N6: `dueDate > "2026-13-01"` (invalid month) → throws `IllegalArgumentException`

### T-SEC-04: Password Reset Token Revocation

**Positive:**
- P1: Request reset → token T1 generated
- P2: Request reset again → token T1 revoked, token T2 generated
- P3: Use T2 → succeeds

**Negative:**
- N1: Use T1 after T2 issued → 400 (already revoked/used)
- N2: Use T2 after T2 used → 400 (already used)
- N3: Request reset for non-existent email → 200 (generic message, no token created)

---

## 16. PostgreSQL Concurrency Test Scenarios

### C-01: Concurrent Organization Activation

**Scenario:** Two simultaneous HTTP requests submit the same valid activation token.

**Setup:**
- One `PENDING_ACTIVATION` organization
- One valid `OrganizationActivationToken` with `expiresAt` in the future

**Execution:**
- Use `CountDownLatch` (same pattern as `PostgresConcurrentTaskClaimTest`) to release two simultaneous requests.
- Both call `POST /api/public/organizations/activate` with the same token.

**Expected outcome:**
- Exactly one request returns 200.
- Exactly one request returns 400 or 409.
- Organization status is `ACTIVE` exactly once.
- Exactly one `TenantUser` exists for the admin email in the tenant.
- The activation token has `status = USED`.
- The audit log contains exactly one `ORGANIZATION_ACTIVATED` event.

**Gate:** `@EnabledIfEnvironmentVariable(named = "FLOW_NEXUS_RUN_PG_CONCURRENCY", matches = "true")`

**Test class:** `PostgresOrgActivationConcurrencyTest`

---

### C-02: Concurrent Refresh Token Use

**Scenario:** Two simultaneous requests use the same valid refresh token.

**Setup:**
- One active tenant user
- One valid `RefreshToken` for that user

**Execution:**
- Two simultaneous `POST /api/auth/refresh` with the same body `{"refreshToken": "<token>"}`.

**Expected outcome:**
- Exactly one request returns 200 with a new access token.
- The other request returns 401 (token reuse detected) OR both succeed if the duplicate-read window is tight enough that both pass the `revokedAt IS NULL` check before either commits.
- If both return 200: on the third use of either rotated token → 401, and the entire family is revoked.
- After the concurrent window: no active refresh tokens exist in the family.

**Note:** This test documents the known concurrency gap in refresh token rotation. The UNIQUE constraint on `token_hash` prevents duplicate inserts. The check-then-revoke is within a single `@Transactional` per JVM instance; across two JVM instances, the gap exists. This is documented as an acceptable risk for single-instance deployments.

**Test class:** `PostgresRefreshTokenConcurrencyTest`  
**Gate:** `FLOW_NEXUS_RUN_PG_CONCURRENCY=true`

---

### C-03: Concurrent Password Reset Request

**Scenario:** Two simultaneous reset requests for the same user.

**Expected outcome:**
- Both tokens are created (acceptable).
- After revocation implementation (SEC-04): one token is revoked by the other's revocation sweep.
- In the worst case, two valid tokens coexist for < 1 second before the second request's revocation sweep catches the first.
- Both tokens expire within 1 hour.

**Gate:** `FLOW_NEXUS_RUN_PG_CONCURRENCY=true`

---

## 17. Backward Compatibility Considerations

| Change | Impact | Migration path |
|---|---|---|
| SEC-01: Publish/archive 403 for employees | Breaking for any client code calling these endpoints as non-Org Admin | No prior behavior documented as correct; failing early is preferable |
| WF-01: Structured 400 on publish | Breaking for clients parsing error strings | Clients should check status code, not message string |
| ATT-01: Upload/download API shape change | Breaking for any attachment integration | Coordinate with frontend and any API consumers |
| BG-01: `OutboxEvent` new fields | Additive JSON fields — no existing field removed | Backward compatible |
| ACT-01: New public endpoint | Additive — no existing endpoint changes | Backward compatible |
| SEC-05: `tokenVersion` bump on role change | Existing active sessions terminated for affected users | Expected behavior; users re-login |
| SEC-04: Password reset token revocation | Prevents using old reset tokens after a new request | Expected security improvement |

---

## 18. Implementation Dependencies

The following dependency ordering is required:

```
INF-01 (CORS)                     ← Independent; can be done first
  │
  ├── ACT-01 (Activation Backend) ← Requires CORS to be testable in browser
  │     └── ACT-02 (Activation Frontend)
  │
  ├── SEC-01 (Workflow Auth)       ← Independent
  ├── SEC-03 (Reset URL token)     ← Independent
  │
  ├── SEC-04 (Reset revocation)    ← Requires new PasswordResetTokenRepository method
  │     └── Optionally: new DB column for explicit revocation (OQ-03)
  │
  ├── SEC-05 (Role change bump)    ← Requires SEC-04 conceptually (both are session management)
  │
  ├── DB-01 (listByTenantId)       ← Independent
  │
  ├── WF-01 (Graph validation)     ← Independent; must precede WF-02 (validator calls evaluator)
  │     ├── WF-02 (ConditionEvaluator date/type)
  │     └── WF-03 (PARALLEL_SPLIT validation, Approach A)
  │
  ├── SEC-02 (Scanner endpoint)    ← Independent of ATT-01; ATT-01 may supersede
  │     └── ATT-01 (Real storage)  ← Independent; large scope, tackle separately
  │
  └── BG-01 (Outbox processor)    ← Independent; requires OQ-09 decision first
        ├── BG-02 (SLA scheduler)
        └── BG-03 (Token cleanup)
```

**Frontend dependencies:**
- `FE-02` (password reset URL) → requires nothing; can be done immediately
- `FE-01` (activation page) → requires ACT-01 backend
- `FE-03` (org management) → requires INF-01 (CORS)
- `FE-04` (employee management) → requires INF-01 (CORS)

---

## 19. Risk and Priority Matrix

| ID | Correction | Priority | Likelihood of harm without fix | Business impact | Implementation effort |
|---|---|---|---|---|---|
| INF-01 | CORS | P1 | CERTAIN (production deployment fails) | CRITICAL | Low (config change) |
| SEC-01 | Workflow publish auth | P1 | HIGH (any employee can publish) | HIGH | Low |
| ACT-01+02 | Org activation (backend+frontend) | P1 | CERTAIN (no orgs can be onboarded) | CRITICAL | Medium |
| SEC-02 | Scanner endpoint auth | P1 | CERTAIN (scanner integration impossible) | MEDIUM | Low |
| SEC-03 | Password reset URL token | P1 | CERTAIN (UX break — no user will paste raw token) | MEDIUM | Low |
| SEC-04 | Reset token revocation | P1 | LOW (requires email interception) | MEDIUM | Low |
| SEC-05 | Role change tokenVersion | P2 | MEDIUM (30-min stale access window) | MEDIUM | Low |
| DB-01 | Full table scan | P2 | CERTAIN at scale | HIGH (performance) | Very low |
| WF-01 | Graph validation | P2 | HIGH (broken workflows can be published) | HIGH (stuck instances) | Medium |
| WF-02 | Condition evaluator date | P2 | HIGH (date conditions silently broken) | MEDIUM | Low |
| WF-03 | Parallel split branch | P2 | MEDIUM (complex graphs only) | MEDIUM | Medium |
| ATT-01 | Real file storage | P1 | CERTAIN (feature non-functional) | HIGH | High |
| BG-01 | Outbox processor | P2 | CERTAIN (reliability guarantee unfulfilled) | HIGH | Medium |
| BG-02 | SLA scheduler | P2 | CERTAIN (SLA tracking inert) | HIGH | Low |
| BG-03 | Token cleanup | P2 | CERTAIN (long-term degradation) | LOW | Very low |
| INF-02 | Distributed rate limiting | P2 | CERTAIN if scaled | MEDIUM | Medium |
| ATT-02 | Signing secret separation | P3 | LOW | LOW | Very low |

---

## 20. Open Questions Requiring Product Owner Approval

The following decisions cannot be made from source code alone and require explicit product owner direction before implementation begins.

---

**OQ-01 — Workflow Publish Permission**

Should workflow publishing be restricted to `ROLE_TENANT_ORG_ADMIN` only, or should it also be grantable to users holding a specific permission code (e.g., `WORKFLOW_PUBLISH`)?

The existing permission set does not include `WORKFLOW_PUBLISH`. Adding it requires seeding a new permission in a Flyway migration.

*Options:*
- A: Restrict to `ROLE_TENANT_ORG_ADMIN` only. Simple, consistent with current admin responsibility model.
- B: Create a new `WORKFLOW_PUBLISH` permission that can be assigned to any custom role. More flexible, requires a new V13 migration entry.

---

**OQ-02 — Scanner Webhook Authentication Model**

Should the malware scanner authenticate using:
- A: A single global scanner API key (simpler, but one key compromise affects all tenants).
- B: Per-tenant scanner keys (more isolated, more complex to manage).
- C: A scoped internal JWT issued by the platform for scanner service accounts (most secure, requires new service account concept).

---

**OQ-03 — Password Reset Token Revocation Strategy**

Should revocation of a prior reset token reuse `markUsed()` (which sets `usedAt`) or should a dedicated `revoke()` method with a separate `revokedAt` column be added?

Using `markUsed()` for revocation makes the token appear "used" in audit history, which is misleading.

Adding a `revokedAt` column requires a V13 migration but produces clean audit semantics.

*Decision needed:* Accept `markUsed()` reuse, or add `revokedAt` column?

---

**OQ-04 — Role Addition tokenVersion Bump**

Should `IdentityUserService.assignRole()` (adding a single role, not replacing) bump `tokenVersion`?

- If yes: users re-login any time they receive a new role, even when the new role only adds capabilities.
- If no: role additions take effect for permissions immediately (permissions are resolved per-request), but the JWT role snapshot lags for up to 30 minutes.

The recommendation is **no** for additive role assignment and **yes** for role replacement/removal. But this is a product policy decision.

---

**OQ-05 — Activation Password Policy**

What are the minimum password requirements for the Organization Admin activation password?

Currently, `AuthService.confirmPasswordReset()` and `InvitationService.acceptInvitation()` accept any non-blank password. The activation flow should enforce a minimum policy consistently.

Suggested policy: minimum 10 characters. Product owner to confirm and specify additional requirements (uppercase, number, special character).

---

**OQ-06 — Workflow Graph Permitted Topologies**

Clarify the following questions about the workflow graph model:

1. Can a workflow have multiple END nodes (e.g., different rejection terminal paths)? Currently the publish validation uses `anyMatch(END)`, not `count(END) == 1`.
2. Can a workflow have zero START nodes (workflow begins at first task phase)?
3. Can a workflow have multiple FORM nodes?
4. Are cycles (revisiting an earlier phase) intentional or forbidden?

The current runtime is designed for a linear ordered sequence; cycles would cause infinite loops. The specification assumes cycles are forbidden.

---

**OQ-07 — ConditionEvaluator Module Placement**

The `ConditionEvaluator` is in `workflowruntime/application`. The proposed `WorkflowGraphValidator` is in `workflowdefinition/application`. The `ModuleBoundaryTest` forbids `workflowdefinition` from accessing `workflowruntime.infrastructure` — but the boundary rule is specifically about `infrastructure`, not `application` packages.

Clarify: Is cross-module access from `workflowdefinition.application` to `workflowruntime.application` acceptable? If not, should the expression validator be duplicated in `workflowdefinition` or moved to `sharedkernel`?

---

**OQ-08 — PARALLEL_SPLIT Explicit Branch Metadata (Approach B)**

Should the `workflow_phases` table receive a `parent_split_phase_id UUID` column (Approach B) in a V13 or V14 migration? This eliminates the sequential scan risk entirely but requires migrating any existing workflow phase data.

This is a schema design decision. Approach A (validation-only fix) is safe for now. Approach B is better long-term.

---

**OQ-09 — Background Processing Infrastructure**

Should background processing use:
- A: Spring Scheduler (`@EnableScheduling` + `@Scheduled`) with ShedLock for multi-instance safety (simple, no new infrastructure dependency).
- B: An external scheduler (Kubernetes CronJob, Quartz Scheduler) that calls the existing REST API endpoints.
- C: A message queue (RabbitMQ, SQS) for event-driven processing.

Option A is recommended for the current stage. Option B is viable if Kubernetes is the deployment target. Option C introduces significant infrastructure complexity that is not justified by current requirements.

---

**OQ-10 — Object Storage Provider**

Which object storage provider is used for attachments?
- S3 (AWS)
- GCS (Google Cloud)
- Azure Blob Storage
- Self-hosted MinIO (S3-compatible)
- Local filesystem (dev/test only)

This determines the dependency (`aws-sdk-java`, `google-cloud-storage`, etc.) and the `ObjectStoragePort` implementation.

---

**OQ-11 — Distributed Tracing**

Should distributed tracing be added in the current phase?

If yes: Micrometer Tracing + Brave (OpenZipkin) is the Spring Boot 3.x standard and requires one new Maven dependency (`spring-boot-starter-actuator` is likely already present, plus `micrometer-tracing-bridge-brave`).

If no: defer to a future observability phase.

---

*End of FlowNexus Security & Architecture Correction Specification*  
*Document prepared from direct source code inspection on 2026-11-30.*  
*No code, schema, or configuration was modified during preparation.*
