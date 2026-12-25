# LLD-01 — Authentication, Identity & Authorization

- **Document ID:** `LLD-01`
- **Title:** Authentication, Identity & Authorization
- **Version:** `3.0`
- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW — PENDING APPROVALS`
- **Task Type:** Low-Level Design Specification (Documentation Only — No Implementation)
- **Primary HLD Baseline:** [15-target-hld-specification.md](file:///E:/Nexora%20v.1/docs/architecture/organization-discovery/15-target-hld-specification.md) (Version `2.0`, `HLD-01`–`HLD-04`, `HLD-08`, `HLD-10`, `M0`–`M1`)
- **Supporting Evidence:** Reports `01`–`14` + live inspection of `apps/api` (`AuthController`, `AuthService`, `JwtTokenService`, `JwtAuthenticationFilter`, `SecurityConfig`, `RbacController`, `RbacService`, `EmployeeLifecycleService`, `InvitationService`, `SupportAccessController`, `SupportAccessService`, Flyway `V1`–`V13`)

> **Classification Legend:**  
> - `[EXISTING & VERIFIED]` — Confirmed in repository source/migrations.  
> - `[PROPOSED]` — Target LLD v2 design pending Product Owner / Security approval.  
> - `[MISSING]` — Capability not identified in inspected repository scope.  
> - `[REQUIRES IMPLEMENTATION]` — Target remediation/feature for `M0` (or `M1`).  
> - `[REQUIRES PO DECISION]` — Explicit Product Owner / Security Architecture decision required.

---

## Version History

| Version | Status | Summary of Changes |
|---|---|---|
| `1.0` | Superseded | Initial LLD-01 covering Sections A–J, 10 diagrams, `V14` scope table, and `M0` test strategy. |
| `2.0` | Superseded | Applied P0 & P1 security/DB/lifecycle corrections: HttpOnly-only refresh cookie transport, separated refresh boundaries, `FOR UPDATE` refresh locking, 3-way tenant check, separated `ASSIGNED_ONLY`/`REQUESTER_OWNED`, support-access canonical paths, `V15` flat-org migration, fail-closed backfill, reactivation challenge, and 24-case test matrix. |
| `3.0` | `PROPOSED FOR PRODUCT OWNER REVIEW — PENDING APPROVALS` | Resolved Section E–J & Readiness inconsistencies: established `TenantUserRoleScope (ACTIVE)` precedence over `primaryDepartmentId`; resolved `scope_type` nullability for `PENDING_SCOPE_REVIEW` & added `REQUESTER_OWNED` to `V14`; verified `V1`/`V9`–`V11` `roles`/`tenant_user_roles` join & idempotent duplicate-free backfill; specified `reactivation_challenges` schema/lifecycle; detailed `ResourceAuthorizationPort` grant/eval-time validation & race handling; specified DB-level scope-aware list queries; refined canonical Section H API matrix; expanded test cases (multi-scope OR, composite FK, `RESOURCE`, null-dept precedence, normal vs. emergency support, suspension vs. JWT/refresh); aligned `HLD-04`/`HLD-01` traceability and readiness verdict. |

---

## Assumptions, Constraints & Security Decision Register

### Assumptions and Constraints
1. PostgreSQL 16 (`infra/docker-compose.yml:3`) is the authoritative database target; `FOR UPDATE` locking and composite FKs must be verified against real PostgreSQL 16.
2. Application remains a Modular Monolith (`HLD-02`); `sharedkernel` contains zero repository/Spring-Data dependencies.
3. No code, SQL migrations, or configuration files are modified by this document.

### Security Decision Register (`[REQUIRES PO DECISION]`)

| Decision ID | Security Question | Options | Recommended Option | Status |
|---|---|---|---|---|
| `SEC-01` | Enforce `emailVerified == true` on `AuthService.loginTenant` for non-admin users? | (A) Enforce `emailVerified == true`; (B) Allow with warning | **Option A** | `REQUIRES PO DECISION` |
| `SEC-02` | Allow a short (e.g., 5s) idempotency grace window for concurrent identical refresh requests vs. strict single-winner rotation? | (A) Strict `FOR UPDATE` single-winner (duplicate returns `409`/`401` without family revocation if within race window, or strict fail); (B) Cached grace response | **Option A** (strict single-winner; no cached token replay) | `REQUIRES PO DECISION` |
| `SEC-03` | Adopt `REQUESTER_OWNED` as a distinct `ScopeType` separate from `ASSIGNED_ONLY`? | (A) Separate `ASSIGNED_ONLY` & `REQUESTER_OWNED`; (B) Merge both | **Option A** | `REQUIRES PO DECISION` |
| `SEC-04` | Enforce breached-password rejection & 12-char minimum in `M0`? | (A) 12-char + complexity + breached-list check; (B) Keep 8-char min (`AuthController.java:233`) | **Option A** | `REQUIRES PO DECISION` |
| `SEC-05` | Require explicit Admin review for legacy `tenant_user_roles` with `department_id IS NULL` (non-`ORG_ADMIN`)? | (A) Quarantine into `PENDING_SCOPE_REVIEW` (ineffective until reviewed); (B) Auto-grant `ORGANIZATION` | **Option A** (fail-closed) | `REQUIRES PO DECISION` |

---

## Section A — Authentication Architecture

### A.1 Tenant & Platform Boundaries (`[EXISTING & VERIFIED]` + `[PROPOSED]`)
- **Organization Identification (`POST /api/auth/identify-organization`, `AuthController.java:47–53` `[EXISTING]`):** Looks up `Organization` by `orgCode`. **Enumeration Consideration (`[PROPOSED]`):** Rate-limit strictly by client IP (`LoginRateLimiter`), return uniform generic errors on unknown/inactive `orgCode`, and never expose internal user counts or admin emails.
- **Tenant Identity Binding (`POST /api/auth/login`, `AuthController.java:55–66` `[EXISTING]`):** Binds `tenantId` + `normalizedEmail` + `BCrypt` verification (`SecurityConfig.java:20–23`). Validates `Organization::isActive` and `TenantUser::isActive`. (`SEC-01`: `emailVerified == true` enforcement `[REQUIRES PO DECISION]`.)
- **Platform Super Admin Boundary (`POST /api/platform/auth/login`, `AuthController.java:68–79` `[EXISTING]`):** Authenticates exclusively against `platform_accounts` + `platform_role_assignments`. `tenantId` is `null`; `scope = PLATFORM`.

### A.2 Trusted Proxy IP, CSRF & Origin Validation (`[REQUIRES IMPLEMENTATION]`)
- **Trusted Proxy IP Resolution:** `AuthController.extractClientIp` (`L211–217`) and `EmailVerificationController.extractClientIp` (`L52–58`) currently trust `X-Forwarded-For` blindly. **Target `M0`:** Configure Spring `server.forward-headers-strategy=NATIVE` (or `ForwardedHeaderFilter`) with explicit trusted proxy CIDRs and read `HttpServletRequest.getRemoteAddr()` directly.
- **CSRF & Origin Validation:** Because `SecurityConfig.java:28` disables Spring CSRF for stateless Bearer APIs while `/api/auth/refresh` and `/api/platform/auth/refresh` accept cookies:
  1. Require `SameSite=Strict` on refresh cookies.
  2. Require custom header `X-FlowNexus-Client` (`AuthController.java:173–176`).
  3. Enforce `Origin` / `Referer` allowlist validation on cookie-authenticated refresh/logout endpoints against configured `flownexus.frontend.base-url` (`application.yml:33`).

### A.3 Password Policy & Exact Error Response Contracts
- **Password Policy:** `BCryptPasswordEncoder` (`[EXISTING]`). Current activation DTO allows `@Size(min = 8, max = 128)` (`AuthController.java:233`). Target `SEC-04` (`[REQUIRES PO DECISION]`): 12-char minimum, character-class diversity, and breached-password check.
- **Error Response Envelope (`GlobalExceptionHandler.java:54–64` `[EXISTING]`):**  
  `{ "timestamp": "iso8601", "status": 401|403|404|429, "error": "string", "message": "non-disclosing message", "path": "/api/...", "correlationId": "mdc-uuid" }`

### Diagram 1 — Tenant Login and Refresh
```mermaid
sequenceDiagram
  autonumber
  participant C as React SPA
  participant RP as Trusted Reverse Proxy [TARGET]
  participant API as AuthController / AuthService
  participant DB as PostgreSQL

  C->>RP: POST /api/auth/identify-organization (orgCode)
  RP->>API: Forward + Validated remoteAddr
  API->>DB: Verify Organization(orgCode, ACTIVE)
  API-->>C: 200 OK (tenantId, orgName)
  C->>API: POST /api/auth/login (tenantId, email, password)
  API->>DB: Verify TenantUser + BCrypt + [SEC-01: emailVerified]
  API->>DB: Insert RefreshToken (scope=TENANT, familyId)
  API-->>C: 200 OK (Access JWT ONLY in JSON) + Set-Cookie fn_refresh (Path=/api/auth)
  C->>API: POST /api/auth/refresh (Cookie fn_refresh + X-FlowNexus-Client + Origin)
  API->>DB: Rotate TENANT RefreshToken (FOR UPDATE)
  API-->>C: 200 OK (New Access JWT) + Set-Cookie rotated fn_refresh
```

### Diagram 2 — Platform Login and Refresh
```mermaid
sequenceDiagram
  autonumber
  participant SA as Platform Super Admin
  participant API as AuthController / AuthService
  participant DB as PostgreSQL

  SA->>API: POST /api/platform/auth/login (email, password)
  API->>DB: Verify PlatformAccount + BCrypt + isActive
  API->>DB: Insert RefreshToken (scope=PLATFORM, tenantId=NULL, familyId)
  API-->>SA: 200 OK (Access JWT scope=PLATFORM ONLY) + Set-Cookie fn_platform_refresh (Path=/api/platform/auth)
  SA->>API: POST /api/platform/auth/refresh [PROPOSED] (Cookie + X-FlowNexus-Client + Origin)
  API->>DB: Rotate PLATFORM RefreshToken (FOR UPDATE)
  API-->>SA: 200 OK (New Platform JWT) + Set-Cookie rotated fn_platform_refresh
```

---

## Section B — JWT and Refresh Token Lifecycle

### B.1 Signing, Key Rotation, `kid` & Clock Skew (`[EXISTING]` + `[PROPOSED]`)
- **Signing Algorithm:** HMAC-SHA256 (`HS256` via JJWT `Keys.hmacShaKeyFor`, `JwtTokenService.java:31` `[EXISTING]`). Startup validation `[PROPOSED]` rejects the dev fallback secret (`application.yml:41`) in non-dev profiles.
- **Key Rotation & `kid` (`[PROPOSED]`):** Include `kid` (Key ID) in the JWT JWS header; `JwtTokenService` maintains an active signing key (`kid` + secret from environment/secrets store) plus previous verification key(s) during the 30-minute overlap window so key rotation does not invalidate valid sessions.
- **Clock Skew Policy (`[PROPOSED]`):** Configure `allowedClockSkewSeconds = 30` in `Jwts.parser()` to tolerate minor NTP drift without extending token lifetime materially.
- **Token Claim Validation Matrix:**

| Claim | Tenant JWT Requirement | Platform JWT Requirement |
|---|---|---|
| `iss` / `aud` `[PROPOSED]` | `flownexus-api` / `flownexus-tenant` | `flownexus-api` / `flownexus-platform` |
| `jti` | Non-blank UUID; absent from `revoked_tokens` | Non-blank UUID; absent from `revoked_tokens` |
| `sub` | `TenantUser.id` (`ACTIVE`) | `PlatformAccount.id` (`ACTIVE`) |
| `scope` | Must equal `TENANT` | Must equal `PLATFORM` |
| `tenantId` / `orgId` | Non-null UUID; `Organization.isActive == true` | Must be `NULL` |
| `tv` (`tokenVersion`) | Must equal `TenantUser.tokenVersion` | Must equal `PlatformAccount.tokenVersion` |

### B.2 Refresh Token Transport & Boundary Isolation (P0 Corrections 3.1 & 3.2)
- **Authoritative Transport (`[PROPOSED]` — resolves JSON vs. Cookie contradiction):**
  - Currently `AuthService.LoginResult` (`AuthService.java:211–219, 280–283`) returns `refreshToken` in JSON **and** `AuthController.writeRefreshCookie` (`L185–198`) sets `fn_refresh`.
  - **Target Design:** Remove `refreshToken` from the JSON response body (`LoginResult` returns only `accessToken`, `accessExpiresAt`, `scope`, `tenantId`, `roles`). Refresh tokens are transmitted **exclusively** via `HttpOnly` cookies. If a future non-browser API client is introduced, it must use a separate explicitly approved OAuth/PAT client policy, never mixing cookie and JSON refresh tokens.
- **Cookie Flags & Path Isolation (`[PROPOSED]` — resolves `/api/auth` vs. `/api/platform/auth` conflict):**
  - **Tenant Cookie (`fn_refresh`):** `HttpOnly=true`, `Secure=true` (in prod / `req.isSecure()`), `SameSite=Strict`, `Path=/api/auth`, `Domain` omitted (host-only), `Max-Age=604800` (7d). Cleared (`Max-Age=0`) on `/api/auth/logout`, `/api/auth/logout-all`, and password reset.
  - **Platform Cookie (`fn_platform_refresh` `[PROPOSED]`):** `HttpOnly=true`, `Secure=true`, `SameSite=Strict`, `Path=/api/platform/auth`, host-only, `Max-Age=604800`. Cleared on `/api/platform/auth/logout` and `/api/platform/auth/logout-all`.
  - **Strict Boundary Check:** `/api/auth/refresh` rejects any `RefreshToken` where `scope != TENANT`; `/api/platform/auth/refresh` `[PROPOSED]` rejects any `RefreshToken` where `scope != PLATFORM`.

### B.3 Concurrent Refresh & Reuse Detection Contract (P0 Correction 3.3)
- **Existing (`AuthService.refresh`, L222–284):** Uses `findByTokenHash` without row locking (`noRollbackFor = BadCredentialsException.class`).
- **Target Concurrency Contract (`[PROPOSED]`):**
  1. Acquire row lock: `SELECT * FROM refresh_tokens WHERE token_hash = :hash FOR UPDATE` inside `@Transactional(isolation = READ_COMMITTED, noRollbackFor = BadCredentialsException.class)`.
  2. **If `revoked_at IS NULL` (Active):** Atomically mark `existing` `revoked_at = now`, `revoked_reason = 'ROTATED'`, `replaced_by_token_id = newId`, and insert the new rotated token in the same `family_id`. **Single winner guaranteed.**
  3. **If `revoked_at IS NOT NULL`:**
     - **Case A — Concurrent Race (`revoked_reason = 'ROTATED'` and `now - revoked_at <= 5s` `[SEC-02]`):** Under Option A (recommended strict single-winner), reject the duplicate request with `401 Unauthorized` (`CONCURRENT_REFRESH_SUPERSEDED`) **without** revoking the entire token family if within the 5-second race window? Wait: for maximum security without silent grace-token replay, Option A rejects the duplicate with `401`; if `now - revoked_at > 5s` (or any replay outside the race window), treat as **confirmed token reuse theft**: revoke all active tokens in `family_id` (`TOKEN_REUSE_DETECTED`), emit `AuditEvent`, and commit the revocation (`noRollbackFor`). *(Whether a 5s race window exempts family revocation vs. always revoking family is tracked in `SEC-02`.)*

### Diagram 3 — Cookie-Based Refresh Lifecycle
```mermaid
flowchart LR
  L["Login"] --> C["Set HttpOnly SameSite=Strict Cookie (No JSON refreshToken)"]
  C --> R["POST /refresh + Cookie + X-FlowNexus-Client + Origin"]
  R --> V{"Cookie Scope == Endpoint Scope?"}
  V -->|No| E401["401 Unauthorized"]
  V -->|Yes| LOCK["SELECT ... FOR UPDATE on refresh_tokens"]
  LOCK --> OK["Rotate Cookie + Return New Access JWT"]
```

### Diagram 4 — Concurrent Refresh Requests
```mermaid
sequenceDiagram
  autonumber
  participant R1 as Request 1 (Token T1)
  participant R2 as Request 2 (Token T1)
  participant DB as PostgreSQL (refresh_tokens)

  par Concurrent Arrival
    R1->>DB: SELECT ... WHERE token_hash=T1 FOR UPDATE (Acquires Lock)
    R2->>DB: SELECT ... WHERE token_hash=T1 FOR UPDATE (Blocks on Row Lock)
  end
  DB-->>R1: T1 (revoked_at IS NULL)
  R1->>DB: UPDATE T1 SET revoked_at=NOW(), reason='ROTATED', replaced_by=T2; INSERT T2; COMMIT
  R1-->>R1: 200 OK (New JWT + T2 Cookie)
  DB-->>R2: Lock Released -> Reads T1 (revoked_at=NOW(), reason='ROTATED')
  R2-->>R2: 401 Unauthorized (Duplicate/Stale Refresh; Audit Logged)
```

### Diagram 5 — Token Reuse Detection
```mermaid
sequenceDiagram
  autonumber
  participant ATK as Attacker / Replay (Old T1)
  participant API as AuthService.refresh
  participant DB as PostgreSQL (refresh_tokens & audit_events)

  ATK->>API: POST /refresh (Already-Rotated T1)
  API->>DB: SELECT ... WHERE token_hash=T1 FOR UPDATE
  DB-->>API: T1 (revoked_at != NULL, outside race window)
  API->>DB: UPDATE refresh_tokens SET revoked_at=NOW(), reason='TOKEN_REUSE_DETECTED' WHERE family_id=F1
  API->>DB: INSERT AuditEvent (TOKEN_REUSE_DETECTED)
  API-->>ATK: 401 Unauthorized (Commit Revocation via noRollbackFor)
```

### Diagram 6 — Tenant / Platform Session Boundary
```mermaid
flowchart LR
  T["Tenant Session (/api/auth/*, fn_refresh Path=/api/auth, scope=TENANT)"] -.->|Blocked 401/403| P_API["/api/platform/**"]
  P["Platform Session (/api/platform/auth/*, fn_platform_refresh Path=/api/platform/auth, scope=PLATFORM)"] -.->|Blocked 401/403| T_API["/api/** (Except Audited SupportAccess)"]
```

---

## Section C — Identity and User Lifecycle

### C.1 Unified Transactional Invalidation Policy (P1 Correction 4.5)
Every security-sensitive mutation executes inside **one `@Transactional` boundary**; if `tokenVersion` bump or refresh-token revocation fails, the entire mutation rolls back (no permission/role/scope change may take effect while old tokens remain valid):

| Mutation Event | `tokenVersion` Bump | Refresh Token Revocation | Audit Event |
|---|---|---|---|
| **Assign / Remove Role** (`RbacService`) `[M0 FIX]` | Yes (affected `TenantUser`) | Yes (all active tenant tokens for user) | `USER_ROLE_CHANGED` |
| **Change Role Permissions** (`OD-6` `[M0/M5]`) | Yes (all users holding that `Role`) | Yes (all active tokens for affected users) | `ROLE_PERMISSIONS_UPDATED` |
| **Change Scope Assignments** (`[M0/M1]`) | Yes (affected `TenantUser`) | Yes (all active tokens for user) | `USER_SCOPE_UPDATED` |
| **Deactivate Employee** (`[EXISTING]`) | Yes | Yes (all active tokens for user) | `EMPLOYEE_DEACTIVATED` |
| **Password Reset / Logout-All** (`[EXISTING]`/`[PROPOSED]`) | Yes | Yes (all active tokens for actor) | `PASSWORD_RESET` / `LOGOUT_ALL` |
| **Organization Suspension** (`[EXISTING]`/`[M0]`) | Checked via `Organization.isActive` per request | Revoke all tenant refresh tokens on suspend `[PROPOSED]` | `ORGANIZATION_SUSPENDED` |

### C.2 Returning Employee Reactivation Identity Challenge (P1 Correction 4.3)
- **Existing Flaw (`EmployeeLifecycleService.reactivate`, L84–92):** Accepts a raw `verifiedIdentity` string matching email or `userCode` in the request body—easily spoofed by anyone knowing the ex-employee's email or `userCode`.
- **Target Design (`[PROPOSED M0]`):**
  1. Admin initiates reactivation -> system generates a single-use, 32-byte `SecureRandom` SHA-256 challenge token (`reactivation_challenges`, 24h expiry, max 5 attempts) sent to the returning employee's **stored `normalized_email`**.
  2. Employee completes/confirms challenge (or Org Admin records an authorized out-of-band verification with mandatory `AuditEvent` justification if email is unreachable).
  3. Service verifies `challenge.status == PENDING`, unexpired, `attempt_count < 5`, and `TenantUser.id` / `user_code` match.
  4. Preserves the exact `TenantUser.id` and immutable `user_code`, validates fresh `departmentId`/`teamId` (5-case matrix) and fresh `roleCodes` + scopes, opens a new `MembershipHistory`, and ensures old tokens remain invalidated.

### C.3 Complete State Transition Matrix

| Lifecycle | Current State | Actor & Preconditions | DB Changes | Audit Event | Token Invalidation | Failure Behavior |
|---|---|---|---|---|---|---|
| **Org Admin Activation** | `Org: PENDING_ACTIVATION` | Public w/ valid `OrganizationActivationToken` (`V12`) | Token `USED`, create `TenantUser` (`ORG_ADMIN`, `emailVerified=true`), `Org -> ACTIVE` | `ORG_ACTIVATED` | None (new user) | Invalid/expired token -> `400`/`409` |
| **Email Verification** | `emailVerified=false` | User w/ valid `EmailVerificationToken` (`V13`) | Token `USED`, `emailVerified=true`, `emailVerifiedAt=now` | `EMAIL_VERIFIED` | None | Expired/used -> `400`; cooldown `429` |
| **Employee Invitation** | *(New)* | `ORG_ADMIN` / `DEPT_MANAGER` (own dept); `CORE==APPROVED` (new org) or `LEGACY_GRANDFATHERED` | Insert `Invitation(PENDING)` with SHA-256 `tokenHash` | `EMPLOYEE_INVITED` | None | Unapproved org -> `409`; bad dept/team -> `400` |
| **Invitation Acceptance** | `Invitation: PENDING` | Invited user w/ valid token; `Organization.isActive == true` `[M0 FIX]` | Token `ACCEPTED`, create `TenantUser(ACTIVE)`, `setPrimaryMembership` `[M0 FIX]`, `TenantUserRole`, `MembershipHistory` | `INVITATION_ACCEPTED` | None | Inactive org -> `409`; expired -> `400` |
| **Employee Deactivation** | `TenantUser: ACTIVE` | `ORG_ADMIN` / `DEPT_MANAGER` (own dept) | `status=INACTIVE`, delete `TenantUserRole`s & scopes, close `MembershipHistory` | `EMPLOYEE_DEACTIVATED` | `tokenVersion++` + revoke all refresh | Cross-dept manager -> `403` |
| **Employee Reactivation** | `TenantUser: INACTIVE` | `ORG_ADMIN` / `DEPT_MANAGER` + verified challenge `[M0 FIX]` | `status=ACTIVE`, preserve `id`/`user_code`, set fresh dept/team/roles/scopes, new `MembershipHistory` | `EMPLOYEE_REACTIVATED` | Keep prior tokens invalid | Failed challenge -> `400`/`403` |
| **Password Reset** | `TenantUser: ACTIVE` | User w/ valid `PasswordResetToken` (`V9`) | Token `used_at=now`, update BCrypt hash | `PASSWORD_RESET` | `tokenVersion++` + revoke all refresh | Invalid/expired token -> `400` |

### Diagram 7 — Employee Invitation and Activation
```mermaid
sequenceDiagram
  autonumber
  participant ADM as Org Admin / Dept Manager
  participant INV as InvitationService
  participant DB as PostgreSQL
  participant EMP as Employee

  ADM->>INV: POST /api/employees/invite (email, deptId, teamId, roleCodes, scopes)
  INV->>INV: Check AuthZ + Core Gate (409 if unapproved new org) + 5-Case Matrix
  INV->>DB: Save Invitation (PENDING, SHA-256 tokenHash) + AuditEvent
  EMP->>INV: POST /api/invitations/accept (token, name, password)
  INV->>DB: Verify Token PENDING & Org.isActive [M0 FIX]
  INV->>DB: Create ACTIVE TenantUser + setPrimaryMembership [M0 FIX] + Roles + Scopes + MembershipHistory
  INV-->>EMP: 201 Created
```

### Diagram 8 — Employee Deactivation and Reactivation
```mermaid
sequenceDiagram
  autonumber
  participant ADM as Org Admin / Dept Manager
  participant ELS as EmployeeLifecycleService
  participant DB as PostgreSQL

  ADM->>ELS: POST /api/employees/{id}/deactivate
  ELS->>DB: status=INACTIVE, tokenVersion++, Revoke RefreshTokens, Delete Roles/Scopes, Close MembershipHistory
  ADM->>ELS: POST /api/employees/{id}/reactivate-challenge
  ELS->>DB: Create Single-Use SHA-256 Challenge (24h, max 5 attempts) -> Email
  ADM->>ELS: POST /api/employees/{id}/reactivate (challengeToken, deptId, teamId, roleCodes, scopes)
  ELS->>DB: Verify Challenge + 5-Case Matrix -> Preserve id/user_code -> status=ACTIVE + New MembershipHistory
```

---

## Section D — Hybrid RBAC Design

### Role & Permission Separation (`[EXISTING]` + `[PROPOSED]`)
1. **Platform Roles (`SCOPE_PLATFORM`, `tenant_id IS NULL`):** `ROLE_PLATFORM_SUPER_ADMIN` (`V10` constraint enforced).
2. **Tenant System-Reserved Roles (`SCOPE_TENANT`, `is_system = true`):** `ROLE_TENANT_ORG_ADMIN`, `ROLE_TENANT_DEPT_MANAGER`, `ROLE_TENANT_EMPLOYEE`.
3. **Custom Tenant Roles (`is_system = false`):** Created via `RbacService.createCustomRole` (`L76–136`), blocking `ROLE_PLATFORM_*` and `RESERVED_SYSTEM_CODES`.
4. **Permission Catalog (`permissions`, `V9:44–50`):** Seeded with `scope = PLATFORM | TENANT`. Tenant roles may only bind `TENANT` permissions.
5. **Same-Assignment Permission-to-Scope Binding Rule (Prevents Cross-Role Leakage):**
   - **Role A grants `P1` (Scope `dept-X`), Role B does not grant `P1` (Scope `dept-Y`):** User has `P1` **only** in `dept-X`, **never** in `dept-Y`.
   - **Role A has `P1` but no scope row (or `NULL` scope):** Denied by default (`403`).
   - **Role B has scope `dept-Y` but does not grant `P1`:** Denied (`403`).
   - Permissions and scopes from different `TenantUserRole` assignments **must never be cross-combined**.

---

## Section E — `AuthorizationScopeEvaluator` & Module Ownership

### E.1 Module Ownership & Acyclic `ResourceAuthorizationPort` Model (`[PROPOSED]`)
- **`sharedkernel`:** Owns framework-independent contracts and value objects only: `AuthorizationEvaluator` (interface), `ResourceTargetDescriptor`, `ScopeType` (`ORGANIZATION`, `DEPARTMENT`, `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `RESOURCE`, `ASSIGNED_ONLY`, `REQUESTER_OWNED`), `AuthenticatedPrincipal`, `OrganizationStatusPort`, and `ResourceAuthorizationPort` (`boolean existsInTenant(UUID tenantId, String resourceType, UUID resourceId)` + `String supportedResourceType()`). **Zero JPA repositories.**
- **`identity`:** Owns concrete `AuthorizationScopeEvaluator implements AuthorizationEvaluator`, reading `TenantUser`, `TenantUserRole`, `TenantUserRoleScope` (`scope_status = 'ACTIVE'`), and `RolePermission`. Injects `List<ResourceAuthorizationPort>` (keyed by `resourceType`) for grant-time `RESOURCE` validation—**zero direct dependencies** on `workflowruntime`, `workflowdefinition`, or `organization` repositories.
- **Domain Modules (`workflowruntime`, `workflowdefinition`, `organization`, `attachments`):** Construct `ResourceTargetDescriptor` from their own persisted DB entities before calling `AuthorizationEvaluator.requireAccess(...)`, and implement `ResourceAuthorizationPort` for any resource types targetable by `RESOURCE` grants.

### E.2 Precedence, Ownership Separation & Deny-by-Default Rules
1. **Authoritative Source vs. Primary Membership Precedence:**
   - **Active `TenantUserRoleScope` rows (`scope_status = 'ACTIVE'`) are the authoritative source for resource authorization.** `TenantUser.primaryDepartmentId` and `primaryTeamId` represent organizational HR membership, not authorization grants.
   - **Null `primaryDepartmentId` Precedence:** If a user holds an `ACTIVE` `TenantUserRoleScope` (e.g., `ORGANIZATION`, `DEPARTMENT = dept-A`, `ASSIGNED_ONLY`, `REQUESTER_OWNED`, or `RESOURCE`), that explicit scope authorizes matching targets **even when `primaryDepartmentId` is `NULL`** (such as flat-org users or an Org Admin). Conversely, if a Department Manager has **neither** an `ACTIVE` `DEPARTMENT` scope **nor** a non-null `primaryDepartmentId`, department-scoped access **denies by default (`403 Forbidden`)**—a `NULL` `primaryDepartmentId` never grants organization-wide access.
2. **3-Way Tenant Identity Consistency:** `AuthorizationScopeEvaluator` verifies `principal.tenantId() == TenantContext.requireTenantId() == target.tenantId()` (loaded from DB). Any mismatch throws `ResourceNotFoundException` (`404`). Client-supplied `tenantId`, `departmentId`, `requesterId`, or `assigneeId` are never trusted.
3. **Separated Ownership Semantics:**
   - `ASSIGNED_ONLY`: Authorizes **only** when `principal.actorId().equals(target.assigneeId())` (derived from persisted DB entity). On task reassignment (`TaskReassignmentHistory`), `assigneeId` updates to the new assignee and the **previous assignee immediately loses `ASSIGNED_ONLY` access**.
   - `REQUESTER_OWNED` (`SEC-03` `[PROPOSED]`): Authorizes **only** when `principal.actorId().equals(target.requesterId())` (derived from persisted DB entity). Never equated with `ASSIGNED_ONLY`.
   - `RESOURCE`: Authorizes **only** an explicit `resource_type` + `resource_id` grant after verifying the resource still exists in `tenantId`.
4. **Same-Assignment `OR` Semantics & Cross-Role Isolation:** Multiple `ACTIVE` `TenantUserRoleScope` rows on the **same** `TenantUserRole` evaluate with **OR** semantics; permissions and scopes from **different** `TenantUserRole` assignments are never combined.
5. **Null Attribute & Deny-by-Default:** Only `scope_status = 'ACTIVE'` rows are evaluated (`PENDING_SCOPE_REVIEW` and `REVOKED` are ignored). If a required scope FK or target attribute is `NULL`, that scope evaluates to `false` (`403 Forbidden` + `AuditEvent`).

### Diagram 9 — `AuthorizationScopeEvaluator`
```mermaid
flowchart TD
  IN["requireAccess(principal, perm, targetFromDB)"] --> T3{"principal.tenantId == TenantContext == target.tenantId?"}
  T3 -->|No| E404["404 Not Found"]
  T3 -->|Yes| ROLES["Load User's Active TenantUserRoles"]
  ROLES --> ITER{"For Each Role Assignment: Grants perm AND Any Scope Row Covers target?"}
  ITER -->|Yes| OK["Permit"]
  ITER -->|No / NULL Scope / NULL Target Attr| E403["AuditEvent(ACCESS_DENIED) -> 403 Forbidden"]
```

### Diagram 10 — Multiple Role Assignment and Scope Evaluation
```mermaid
flowchart LR
  U["User"] --> R1["Role Assignment 1: Role A (Perm P1) -> Scopes: dept-X OR dept-Z"]
  U --> R2["Role Assignment 2: Role B (Perm P2) -> Scope: dept-Y"]
  R1 -->|P1 on dept-Z| ALLOW["Permit"]
  R1 -.->|P1 on dept-Y| DENY["403 Denied (No Cross-Role Leakage)"]
  R2 -.->|P1 on dept-Y| DENY
```

---

## Section F — Scope Persistence Model (`[PROPOSED]`)

### F.1 Typed Nullable FK Design & `RESOURCE` Scope Integrity
`tenant_user_role_scopes` uses **typed nullable FK columns** with PostgreSQL composite tenant FKs (`FOREIGN KEY (tenant_id, <unit>_id) REFERENCES <unit_table>(tenant_id, id)`) for homogeneous org-unit tables (`DEPARTMENT`, `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`).

- **`RESOURCE` Scope Integrity, Grant/Eval Validation & Concurrency:**
  1. Generic `(resource_type, resource_id)` has **no conventional heterogeneous PostgreSQL FK** across `workflow_instances`, `workflow_definitions`, and `discovery_documents`.
  2. **Grant-Time Validation:** Before persisting a `RESOURCE` scope, the service invokes `ResourceAuthorizationPort.existsInTenant(tenantId, resourceType, resourceId)` against persisted DB state, rejecting nonexistent or cross-tenant targets (`404`/`400`).
  3. **Evaluation-Time Validation & Race Handling:** Inside the service transaction, the domain module loads the persisted target entity by `(tenantId, resourceId)` before invoking `AuthorizationEvaluator.requireAccess(...)`. If the resource was deleted or reassigned mid-flight between grant and evaluation (or concurrent transaction), the DB lookup returns empty (`404 Not Found`) or updated attributes (`403 Forbidden`), failing closed safely.
- **Scope Status, Nullability & `CHECK` Constraints (Resolves `PENDING_SCOPE_REVIEW` Contradiction):**
  - `scope_status VARCHAR(32) NOT NULL CHECK (scope_status IN ('ACTIVE', 'PENDING_SCOPE_REVIEW', 'REVOKED'))` — **only `ACTIVE` rows are evaluated**.
  - `scope_type VARCHAR(32) NULL` (nullable **only** when `scope_status = 'PENDING_SCOPE_REVIEW'`):
    - When `scope_status = 'PENDING_SCOPE_REVIEW'`: `scope_type IS NULL` and all unit/resource columns **must be `NULL`** (guarantees pending-review rows cannot grant any effective authorization).
    - When `scope_status IN ('ACTIVE', 'REVOKED')`: `scope_type IN ('ORGANIZATION', 'DEPARTMENT', 'TEAM', 'BUSINESS_UNIT', 'BRANCH', 'LOCATION', 'RESOURCE', 'ASSIGNED_ONLY', 'REQUESTER_OWNED')`:
      - `ORGANIZATION`, `ASSIGNED_ONLY`, `REQUESTER_OWNED`: all typed unit/resource columns **must be `NULL`**.
      - `DEPARTMENT` (and `M1` `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`): the corresponding typed FK **must be `NOT NULL`**.
      - `RESOURCE`: `resource_type` and `resource_id` **must be `NOT NULL`**.
- **Duplicate Scope Prevention:** `CREATE UNIQUE INDEX uq_turs_active_scope ON tenant_user_role_scopes (tenant_id, tenant_user_role_id, scope_type, department_id, resource_type, resource_id) NULLS NOT DISTINCT WHERE scope_status = 'ACTIVE'` (PostgreSQL 15+ `NULLS NOT DISTINCT`).

---

## Section G — Authorization Enforcement & Platform Support Access

### G.1 Layered Enforcement & DB-Level Scope-Aware List Queries
1. **Controller:** Coarse scope (`SCOPE_TENANT` vs `SCOPE_PLATFORM`) and `@PreAuthorize` checks.
2. **Application Service & Domain:** Load persisted entity from DB, build `ResourceTargetDescriptor`, invoke `AuthorizationEvaluator.requireAccess(...)`.
3. **Database-Level Scope-Aware List Queries (No Unrestricted In-Memory Filtering):**
   - Never load tenant-wide collections in Java memory (replace `IdentityUserService.listByTenantId` `findAll().stream()`) and never assume `primaryDepartmentId` alone represents every active scope.
   - All list queries (`employees`, `invitations`, `queued tasks`, `workflow definitions`, `dashboards`) must filter in SQL/JPQL by `tenant_id = :tenantId` **and** join/exist-check against `tenant_user_roles` + `tenant_user_role_scopes` (`scope_status = 'ACTIVE'`) for the required permission and matching scope (`ORGANIZATION`, `DEPARTMENT`, `TEAM`, `ASSIGNED_ONLY`, `REQUESTER_OWNED`).

### G.2 Canonical Platform Support Access Architecture (P0 Correction 3.7)
Inspected in `SupportAccessController.java:25–80` and `SupportAccessService.java:21–100` (`[EXISTING & VERIFIED]`):
- **Canonical Endpoints:**
  - Platform Super Admin (`SCOPE_PLATFORM` + `ROLE_PLATFORM_SUPER_ADMIN`): `/api/platform/support-access/request`, `/emergency`, `/{sessionId}/tenant-summary`, `/{sessionId}/review-audit`.
  - Tenant Org Admin (`SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN`): `/api/support-access`, `/{sessionId}/approve`, `/{sessionId}/revoke`.
- **Boundary & Attribution Rules:**
  - A Platform Super Admin **never** becomes a `TenantUser` or receives `SCOPE_TENANT` authorities.
  - `SupportAccessService` validates `session.status == ACTIVE`, `now < expiresAt` (capped 1–4h), and `session.platformActorId == principal.actorId()`.
  - Every support action records **both** platform attribution (`platformActorId`, `ROLE_PLATFORM_SUPER_ADMIN`) and tenant context (`tenantId`, `organizationId`) in `audit_events` (`PLATFORM` and `TENANT` scopes for emergency access).

### Diagram 11 — Platform Controlled Support Access
```mermaid
sequenceDiagram
  autonumber
  participant SA as Platform Super Admin (SCOPE_PLATFORM)
  participant OA as Tenant Org Admin (SCOPE_TENANT)
  participant SAC as SupportAccessController
  participant DB as PostgreSQL (support_access_sessions & audit_events)

  SA->>SAC: POST /api/platform/support-access/request (tenantId, reason, hours<=4)
  SAC->>DB: Save PENDING_ORG_APPROVAL + AuditEvent(PLATFORM)
  OA->>SAC: POST /api/support-access/{id}/approve (SCOPE_TENANT + ORG_ADMIN)
  SAC->>DB: Status=ACTIVE + AuditEvent(TENANT)
  SA->>SAC: GET /api/platform/support-access/{id}/tenant-summary
  SAC->>DB: Verify ACTIVE, Unexpired, platformActorId Match -> Read-Only Summary
  Note over SA,DB: Platform principal never enters SCOPE_TENANT
```

---

## Section H — Canonical API Security Matrix (Endpoint Boundary Matrix)

| Endpoint Group | Method | Auth Boundary | Required Permission / Role | Required Scope | Ownership / Rule | Tenant Check | CSRF | Denial |
|---|---|---|---|---|---|---|---|---|
| `/api/auth/identify-organization`, `/login`, `/forgot-password`, `/reset-password`, `/activate-organization/**`, `/invitations/accept` | `POST`/`GET` | Public | `permitAll` | Public | Rate-limited; token-hash | `orgCode`/`tenantId` | No (stateless) | `400`/`401`/`429` |
| `/api/auth/refresh` | `POST` | Cookie (`fn_refresh`) | Valid `TENANT` refresh token | `TENANT` | `FOR UPDATE` rotation | `refresh_tokens.tenant_id` | **Yes** (`SameSite=Strict` + `X-FlowNexus-Client` + `Origin`) | `401`/`403` |
| `/api/auth/logout`, `/logout-all` `[PROPOSED]` | `POST` | `SCOPE_TENANT` + Cookie | Authenticated Tenant | `TENANT` | Own `jti` / `actorId` | `TenantContext` | **Yes** (`X-FlowNexus-Client` + `Origin`) | `401` |
| `/api/platform/auth/login` | `POST` | Public | `permitAll` | Public | `PlatformAccount` only | `tenantId == null` | No | `401`/`429` |
| `/api/platform/auth/refresh` `[PROPOSED]` | `POST` | Cookie (`fn_platform_refresh`) | Valid `PLATFORM` refresh token | `PLATFORM` | `FOR UPDATE` rotation | `tenantId == null` | **Yes** (`SameSite=Strict` + `X-FlowNexus-Client` + `Origin`) | `401`/`403` |
| `/api/platform/auth/logout`, `/logout-all` `[PROPOSED]` | `POST` | `SCOPE_PLATFORM` + Cookie | `ROLE_PLATFORM_SUPER_ADMIN` | `PLATFORM` | Own `jti` / `actorId` | `tenantId == null` | **Yes** (`X-FlowNexus-Client` + `Origin`) | `401`/`403` |
| `/api/platform/support-access/request`, `/emergency` | `POST` | `SCOPE_PLATFORM` | `ROLE_PLATFORM_SUPER_ADMIN` | `PLATFORM` | `reason` (+ `incidentReference` for emergency); max 4h | Explicit `req.tenantId` | Bearer JWT | `400`/`401`/`403`/`404` |
| `/api/platform/support-access/{id}/tenant-summary`, `/review-audit` | `GET`/`POST` | `SCOPE_PLATFORM` | `ROLE_PLATFORM_SUPER_ADMIN` | `PLATFORM` | `SupportAccessSession` `ACTIVE`, unexpired, `platformActorId` match | Session `tenantId` | Bearer JWT | `401`/`403`/`404` |
| `/api/support-access`, `/{id}/approve`, `/{id}/revoke` | `GET`/`POST` | `SCOPE_TENANT` | `ROLE_TENANT_ORG_ADMIN` | `ORGANIZATION` | Tenant's own support sessions | `TenantContext` | Bearer JWT | `403`/`404` |
| `/api/rbac/**` | `GET`/`POST` | `SCOPE_TENANT` | `ORG_ADMIN` or `RBAC_ROLE_MANAGE` | `ORGANIZATION` | Blocks `ROLE_PLATFORM_*` & escalation | `TenantContext` | Bearer JWT | `403`/`404` |
| `/api/departments/**` | `GET`/`POST`/`PATCH` | `SCOPE_TENANT` | `ORG_ADMIN` or `ORG_DEPT_MANAGE` | `ORGANIZATION` or `DEPARTMENT` | `rename`/`archive` own dept `[M0 FIX]` | Composite `(tenant_id, id)` | Bearer JWT | `403`/`404` |
| `/api/employees/**` | `GET`/`POST` | `SCOPE_TENANT` | `ORG_ADMIN` or `DEPT_MANAGER` | `ORGANIZATION` or `DEPARTMENT` | DB-scoped list/mutate `[M0 FIX]` | `TenantContext` | Bearer JWT | `403`/`404` |
| `/api/employees/invite`, `/api/invitations` | `POST`/`GET` | `SCOPE_TENANT` | `ORG_ADMIN` or `DEPT_MANAGER` | `ORGANIZATION` or `DEPARTMENT` | `CORE==APPROVED` / `LEGACY_GRANDFATHERED`; 5-case matrix | `TenantContext` | Bearer JWT | `403`/`409` |
| `/api/workflows/**` (Definitions) | `GET`/`POST`/`PATCH` | `SCOPE_TENANT` | `ORG_ADMIN`, `WORKFLOW_MANAGE`, or `DEPT_MANAGER` `[M0 FIX]` | `ORGANIZATION` (Org Admin/WF Mgr) or `DEPARTMENT` (Dept Mgr own dept) | Definition `departmentId` matches scope | `TenantContext` | Bearer JWT | `403`/`404` |
| `/api/instances/**`, `/api/tasks/**` | `GET`/`POST` | `SCOPE_TENANT` | Task / Workflow perms | `ORGANIZATION`, `DEPARTMENT`, `TEAM`, `ASSIGNED_ONLY`, `REQUESTER_OWNED` | Current `assigneeId` or `requesterId` | `TenantContext` | Bearer JWT | `403`/`404` |
| `/api/attachments` (Upload / Register) | `POST` | `SCOPE_TENANT` | `WORKFLOW_EXECUTE` / Instance access | Inherited from `WorkflowInstance` | Persisted as `PENDING`/`QUARANTINED` (`10 MB`, allowed MIME/magic-byte) | `TenantContext` | Bearer JWT | `400`/`403`/`404` |
| `/api/attachments/{id}/download` | `GET` | `SCOPE_TENANT` | Attachment / Instance access | Inherited from `WorkflowInstance` | **Requires `scanStatus == CLEAN`** + valid HMAC signed URL | `TenantContext` | Bearer JWT | `403`/`404`/`409` |

---

## Section I — Database Design & Migration Dependencies

### I.1 Verified Schema & `V14` / `V15` Migration Dependency Matrix
- **Verified `V1`/`V9`–`V11` Schema:** `tenant_user_roles` (`V1:48–54`, `V9:61–66`) has `id PK`, `tenant_id`, `user_id`, `role_code`, `role_id -> roles(id)`, `department_id -> departments(id)`. `roles` (`V9:28–40`, `V10:5–11`, `V11:2–6`) has `id PK`, `tenant_id`, `scope`, `code`, `uq_roles_scope_tenant_code NULLS NOT DISTINCT`.

| Migration | Phase | Scope & Impact | Dependencies |
|---|---|---|---|
| `V1`–`V13` `[EXISTING]` | Baseline | Identity, Org (`V2` `NOT NULL` dept/team), Workflow (`V4` nullable `target_department_id`), RBAC (`V9`–`V11`), Activation (`V12`), Verification (`V13`) | Applied |
| `V14__authorization_scopes_m0.sql` `[PROPOSED]` | `M0` | `UNIQUE (tenant_id, id)` on `departments`, `tenant_user_roles`, `tenant_users`; create `tenant_user_role_scopes` (nullable `scope_type` when `PENDING_SCOPE_REVIEW`, `REQUESTER_OWNED` in `CHECK`, `uq_turs_active_scope`); create `reactivation_challenges`; idempotent fail-closed legacy backfill | `V1`–`V13` |
| `V15__flat_org_and_units_m1.sql` `[PROPOSED]` | `M1` | Alter `invitations` & `membership_history` `department_id`/`team_id` to **nullable** (`OD-1`); add `business_units`, `branches`, `locations`, `designations`, `employee_categories`, `department_relationships` with composite `(tenant_id, id)` FKs; extend `tenant_user_role_scopes` with `team_id`, `business_unit_id`, `branch_id`, `location_id` | `V14` |

### I.2 `reactivation_challenges` Schema & Lifecycle (`V14` `[PROPOSED]`)
- **Columns:** `id UUID PK`, `tenant_id UUID NOT NULL`, `user_id UUID NOT NULL`, `token_hash VARCHAR(128) NOT NULL UNIQUE`, `status VARCHAR(32) NOT NULL CHECK (status IN ('PENDING','USED','EXPIRED','REVOKED'))`, `attempt_count INT NOT NULL DEFAULT 0`, `expires_at TIMESTAMPTZ NOT NULL`, `created_at TIMESTAMPTZ NOT NULL`, `used_at TIMESTAMPTZ NULL`.
- **Constraints & Indexes:** `FOREIGN KEY (tenant_id, user_id) REFERENCES tenant_users(tenant_id, id)`; `INDEX idx_reactivation_tenant_user (tenant_id, user_id, status)`. Single-use, 24h TTL, max 5 attempts before `REVOKED`.

### I.3 Deterministic Idempotent Legacy Scope Backfill (`V14`)
1. **Resolve via `roles` Relationship (`JOIN roles r ON r.id = tur.role_id`):**
   - `r.code = 'ROLE_TENANT_ORG_ADMIN' AND r.scope = 'TENANT'` → `scope_type = 'ORGANIZATION'`, `scope_status = 'ACTIVE'`, `backfill_source = 'V14_ORG_ADMIN_RULE'`.
   - `tur.department_id IS NOT NULL` → `scope_type = 'DEPARTMENT'`, `department_id = tur.department_id`, `scope_status = 'ACTIVE'`, `backfill_source = 'V14_EXPLICIT_DEPT'`.
   - Ambiguous (`tur.department_id IS NULL` and not `ROLE_TENANT_ORG_ADMIN`) → `scope_type = NULL`, `scope_status = 'PENDING_SCOPE_REVIEW'`, `backfill_source = 'V14_AMBIGUOUS_PENDING'` (effective permissions = **none** until reviewed) + emit `AuditEvent` (`LEGACY_SCOPE_PENDING_REVIEW`).
2. **Idempotency:** Use `WHERE NOT EXISTS (SELECT 1 FROM tenant_user_role_scopes s WHERE s.tenant_user_role_id = tur.id)` so re-running or recovering `V14` never creates duplicates.
3. **Reconciliation Query:** `SELECT tur.tenant_id, tur.id FROM tenant_user_roles tur LEFT JOIN tenant_user_role_scopes s ON s.tenant_user_role_id = tur.id WHERE s.id IS NULL;` must return `0` rows.

### I.4 Flat Organization Migration (`V15`)
- `invitations.department_id`, `invitations.team_id`, `membership_history.department_id`, `membership_history.team_id` (`V2:40–60`) become **nullable**; `tenant_users.primary_*` (`V1:38–39`) and `workflow_tasks.target_department_id` (`V4:40`) remain nullable. Forward-only additive migrations with isolated PostgreSQL restore drills.

### Diagram 12 — Legacy Scope Backfill and Review
```mermaid
flowchart LR
  TUR["Existing tenant_user_roles (V9)"] --> CHK{"Role & department_id?"}
  CHK -->|ROLE_TENANT_ORG_ADMIN| ORG["ORGANIZATION (ACTIVE)"]
  CHK -->|department_id NOT NULL| DEPT["DEPARTMENT (ACTIVE)"]
  CHK -->|Ambiguous: NULL dept & non-ORG_ADMIN| PEND["PENDING_SCOPE_REVIEW (Ineffective / Denied by Default)"]
  PEND -->|Org Admin Assigns Scope| ACT["ACTIVE Scope + AuditEvent + tokenVersion++"]
```

---

## Section J — Threat Model (`[EXISTING]` + `[PROPOSED M0]`)

| Threat | Attack Scenario & Impact | Existing Mitigation | Proposed `M0` Mitigation | Verification Test |
|---|---|---|---|---|
| **Platform/Tenant session confusion** | Platform JWT/cookie used on Tenant API or `/api/auth/refresh` | `SecurityConfig` scope prefix | Separate `/api/platform/auth/refresh` + cookie path + endpoint scope check | Tests 1, 2, 3, 4 |
| **CSRF / Cookie leakage** | Cross-site form/fetch submits `fn_refresh` cookie | `SameSite=Strict` + `X-FlowNexus-Client` | Add `Origin`/`Referer` allowlist + remove `refreshToken` from JSON | Test 5 |
| **Refresh-token race / replay** | Concurrent refresh triggers false theft, or stolen token replayed | `TOKEN_REUSE_DETECTED` family revoke | `SELECT ... FOR UPDATE` serialization + `SEC-02` policy | Tests 7, 8 |
| **Role/scope stale authorization** | Demoted user keeps old JWT permissions for 30m | `tokenVersion` checked per request | Bump `tokenVersion` + revoke refresh on role/scope change | Tests 9, 10 |
| **Scope backfill privilege expansion** | Ambiguous null-dept role auto-granted `ORGANIZATION` | N/A | Quarantine as `PENDING_SCOPE_REVIEW` (fail-closed) | Test 20 |
| **Resource-ref integrity failure** | `RESOURCE` scope points to nonexistent/cross-tenant ID | N/A | `ResourceAuthorizationPort.existsInTenant` check | Test 18 |
| **Support-access abuse & audit failure** | Platform admin accesses tenant unapproved or unattributed | `SupportAccessService` | Dual-scope `AuditEvent` + expiry/revocation + zero `SCOPE_TENANT` leak | Tests 22, 23 |
| **Trusted proxy IP spoofing** | Attacker spoofs `X-Forwarded-For` to bypass `LoginRateLimiter` | None (`extractClientIp` trusts header) | `forward-headers-strategy` trusted proxy CIDRs only | Test 6 |

---

## Expanded Test Matrix (All 24 Mandatory Cases)

| # | Test Case | Setup | Action | Expected Status / Result | Expected DB / Audit Effect |
|---|---|---|---|---|---|
| 1 | Platform JWT -> Tenant API | Valid Platform JWT | `GET /api/departments` | `403 Forbidden` | No tenant data returned |
| 2 | Tenant JWT -> Platform API | Valid Tenant JWT | `GET /api/platform/organizations` | `403 Forbidden` | No platform data returned |
| 3 | Tenant refresh cookie -> Platform refresh | Valid `fn_refresh` (`TENANT`) | `POST /api/platform/auth/refresh` | `401 Unauthorized` | Token not rotated |
| 4 | Platform refresh cookie -> Tenant refresh | Valid `fn_platform_refresh` (`PLATFORM`) | `POST /api/auth/refresh` | `401 Unauthorized` | Token not rotated |
| 5 | Missing/invalid CSRF header or Origin | Valid `fn_refresh` cookie | `POST /api/auth/refresh` without `X-FlowNexus-Client` / bad `Origin` | `401`/`403` | Token not rotated |
| 6 | Untrusted forwarded IP spoofing | Untrusted client IP sends `X-Forwarded-For` | 41 login attempts from same socket IP | `429 Too Many Requests` on 41st | Rate limiter keys on `remoteAddr` |
| 7 | Two concurrent refresh requests | Active `T1` in `refresh_tokens` | 2 threads call `POST /api/auth/refresh` simultaneously | 1 `200 OK` (`T2`), 1 `401` | `T1` `ROTATED`; `T2` active (`SEC-02`) |
| 8 | Reuse of already-rotated token | `T1` rotated to `T2` (`>5s` ago) | Replay `T1` | `401 Unauthorized` | Entire `family_id` revoked (`TOKEN_REUSE_DETECTED`) + `AuditEvent` |
| 9 | Role change invalidates old tokens | Active user JWT (`tv=1`) + refresh | Admin assigns/removes role | Next API & refresh -> `401` | `tokenVersion=2`, refresh revoked, `AuditEvent` |
| 10 | Scope change invalidates old authz | Active manager JWT (`dept-A`) | Admin changes scope to `dept-B` | Old JWT -> `401`; new JWT denies `dept-A` (`403`) | `tokenVersion++`, `USER_SCOPE_UPDATED` |
| 11 | Dept Manager -> another department | Manager scoped to `dept-A` | `PATCH /api/departments/dept-B` | `403 Forbidden` | `ACCESS_DENIED` `AuditEvent` |
| 12 | Dept Manager `NULL` primary dept (no active scope vs. active scope) | (A) `primary_department_id=NULL`, no `ACTIVE` `DEPARTMENT` scope; (B) `primary_department_id=NULL` WITH `ACTIVE` `DEPARTMENT` scope `dept-A` | `GET /api/employees` / dept action | (A) `403 Forbidden`; (B) `200 OK` on `dept-A` | Precedence of `TenantUserRoleScope` over `primaryDepartmentId` verified |
| 13 | Employee -> assigned task & reassignment | Task `assigneeId = emp1`, then reassigned to `emp2` | `emp1` completes before & after reassign | `200 OK` before; `403` after reassign | `emp1` loses `ASSIGNED_ONLY` immediately |
| 14 | Employee -> requester-owned resource | Instance `requesterId = emp1` | `GET /api/instances/{id}` (`REQUESTER_OWNED`) | `200 OK` | Permitted without `ASSIGNED_ONLY` |
| 15 | Employee -> another's private resource | Instance `requesterId = emp2` | `GET /api/instances/{id}` by `emp1` | `403 Forbidden` | `ACCESS_DENIED` `AuditEvent` |
| 16 | Multiple scopes (OR) & cross-role leakage | Role A (`P1`, `dept-X` OR `dept-Z`); Role B (`P2`, `dept-Y`) | User calls `P1` on `dept-Z` (pos) and `P1` on `dept-Y` (neg) | `200 OK` on `dept-Z`; `403` on `dept-Y` | Same-assignment OR works; no cross-role leakage |
| 17 | Composite FK integrity (PostgreSQL 16) | `dept-A` in `tenant-1`; `dept-B` in `tenant-2` | Insert `tenant_user_role_scopes` `(tenant-1, dept-A)` & `(tenant-1, dept-B)` | `(tenant-1, dept-A)` succeeds; `(tenant-1, dept-B)` FK fails | Rejected by PostgreSQL 16 |
| 18 | Nonexistent & cross-tenant `RESOURCE` ref | Nonexistent UUID & `resource_id` in `tenant-2` | Grant `RESOURCE` in `tenant-1` | `404`/`400` | `ResourceAuthorizationPort` rejects both before insert |
| 19 | Flat org invite (no dept/team) | Flat org (`hasDepartments=false`) | `POST /api/employees/invite` (`null` dept/team) | `201 Created` | `Invitation` & `TenantUser` persisted with `NULL` dept/team |
| 20 | Legacy ambiguous scope assignment | `V14` backfill on `NULL`-dept non-admin | User invokes privileged endpoint | `403 Forbidden` | `scope_status = PENDING_SCOPE_REVIEW` (`scope_type = NULL`) |
| 21 | Returning employee challenge failure | Deactivated user | `reactivate` with wrong/expired challenge | `400`/`403` | `attempt_count++`; user stays `INACTIVE` |
| 22 | Support session normal & emergency flows + expiry | Normal (`PENDING_ORG_APPROVAL` -> `APPROVED`) vs. `EMERGENCY` vs. expired/revoked | `GET .../tenant-summary` | Normal requires Org Admin approval; Emergency active immediately; expired/revoked -> `403` | State & expiry enforced |
| 23 | Support-access audit attribution | Emergency support session | Activate & read summary | `200 OK` | `AuditEvent` in both `PLATFORM` & `TENANT` with `platformActorId` |
| 24 | Org suspension invalidates JWT & refresh | Active tenant JWT + refresh token | Platform suspends org -> call API & `/api/auth/refresh` | Both return `401 Unauthorized` | Refresh tokens revoked + `ORGANIZATION_SUSPENDED` |

---

## Updated Traceability Matrix

| LLD-01 Design Element | Report 15 Section | HLD Decision | OD Decision | AD Decision | Repo Evidence & Status | Milestone |
|---|---|---|---|---|---|---|
| Tenant & Platform Login, Cookie Transport, CSRF | Sec 6, Sec 14 | `HLD-04`, `HLD-10` | — | `AD-01` | `AuthController.java`, `SecurityConfig.java` `[EXISTING]` / Cookie-only & `/platform/auth/refresh` `[PROPOSED]` | `M0` |
| `FOR UPDATE` Refresh Concurrency & `tokenVersion` | Sec 6 | `HLD-04` | `OD-6` | `AD-10` | `AuthService.java:222–284` `[EXISTING]` / Lock & role-bump `[REQUIRES IMPLEMENTATION]` | `M0` |
| `AuthorizationScopeEvaluator` & Acyclic Ports | Sec 5, Sec 6 | `HLD-02`, `HLD-04` | — | `AD-01` | `TenantContext.java` `[EXISTING]` / `sharedkernel` SPI + `identity` impl `[PROPOSED]` | `M0` |
| `tenant_user_role_scopes` & Fail-Closed Backfill | Sec 6 | `HLD-04` (primary), `HLD-01` (composite FK/shared schema) | — | `AD-01` | `TenantUserRole.java:30`, `V1:48–54`, `V9:28–108` `[EXISTING]` / `V14` `[PROPOSED]` | `M0`, `M1` |
| Flat Org Nullability (`invitations`, `membership_history`) | Sec 7, Sec 8 | `HLD-03` (model), `HLD-01` (shared schema) | `OD-1` | `AD-02` | `V2:40–60` `NOT NULL` `[EXISTING]` / `V15` nullable `[PROPOSED]` | `M1` |
| Single Primary Membership & `reactivation_challenges` | Sec 7 | `HLD-03` | `OD-4` | `AD-11` | `EmployeeLifecycleService.java:68–144` `[EXISTING]` / Challenge `[PROPOSED]` | `M0`, `M1` |
| Platform Support Access Governance | Sec 5, Sec 6 | `HLD-02`, `HLD-04` | — | — | `SupportAccessController.java`, `SupportAccessService.java` `[EXISTING & VERIFIED]` | `M0` |

*(Note: `OD-1`/`AD-02` map to `HLD-03` flat organization model, distinct from `HLD-01` shared-schema tenancy; `OD-2` maps to `AD-08`/`HLD-09`, distinct from `AD-05` Discovery lifecycle.)*

---

## Unresolved Decisions & Final Readiness Verdict

- **Unresolved Decisions Requiring PO / Security Sign-Off:** `SEC-01` through `SEC-05` (Security Decision Register), plus `HLD-01`–`HLD-04`, `OD-1`, `OD-4`, `OD-6`, `AD-01`, `AD-02`, `AD-10`, `AD-11`.
- **LLD-01 Version 3 Verdict:** **`READY FOR REVIEW — PENDING PRODUCT OWNER / SECURITY APPROVALS`** (implementation must not begin until `SEC-01`–`SEC-05` and `HLD-01`–`HLD-04` are explicitly approved).
