# 13 — Consolidated Architecture Assessment (Phase B)

**Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL` (Design & Assessment Only — Not Implemented)  
**Inputs Inspected:** `01-requirements-analysis.md` through `12-implementation-roadmap.md`, plus live source verification (`apps/api`, `apps/web`, Flyway `V1`–`V13`)  
**Purpose:** Central architecture reference for HLD, LLD, implementation planning, and Product Owner decisions.

---

## 1. Consolidated Findings

| # | Capability / Requirement | Classification | Verified Evidence & Distinction (Implemented vs. Schema/UI Only) |
|---|---|---|---|
| 1 | Multi-tenant isolation & server-derived context | `SUPPORTED` | `TenantContext.requireTenantId()`, `JwtAuthenticationFilter.java:47-66`. Enforced across repositories and services; cross-tenant lookups return `404`. |
| 2 | Platform vs. Tenant scope separation | `SUPPORTED` | `RoleConstants.java:11-20`, `SecurityConfig.java:45-46`, `V10` constraints. Strictly enforced at filter, method (`@PreAuthorize`), and DB levels. |
| 3 | Org provisioning, activation & email verification | `SUPPORTED` | `PlatformOrganizationService`, `OrganizationActivationToken` (`V12`), `EmailVerificationService` (`V13`), `ActivateOrganizationPage.tsx`, `VerifyEmailPage.tsx`. |
| 4 | Dynamic tenant Departments & Teams | `SUPPORTED` | `OrganizationController.java:33-89`, `Department.java`, `Team.java` (`V2`), `OrgAdminDashboard.tsx`. Arbitrary tenant-defined names; no hardcoded industry values. |
| 5 | Custom tenant Roles from platform Permissions | `SUPPORTED` (Backend) / `PARTIALLY_SUPPORTED` (UI) | `RbacService.createCustomRole()` (`RbacService.java:75-136`), `RbacController.java:47-60`, `V9:76-84`. **UI gap:** `OrgAdminDashboard.tsx:449-453` hardcodes 3 system roles in the invitation dropdown instead of calling `GET /api/rbac/roles`. |
| 6 | Flat / departmentless organizations | `CONFLICT` | `TenantUser.primary_department_id` and `primary_team_id` (`V1:38-39`, `TenantUser.java:46-50`) are nullable `UUID`s (with no DB-level FKs), and `workflow_tasks.target_department_id` (`V4:40`) is nullable, **but** `invitations.department_id`, `invitations.team_id`, `membership_history.department_id`, and `membership_history.team_id` (`V2:40-60`) are `NOT NULL`, and `EmployeeController.InviteRequest:120` enforces `@NotNull teamId`. |
| 7 | Business Units, Branches, Locations, Designations, Categories | `NOT_SUPPORTED` | No entities, tables, or APIs exist in `V1`–`V13`. (Targeted for M1.) |
| 8 | Department relationships & dependencies (distinct from workflow routing) | `NOT_SUPPORTED` | Workflow routing (`WorkflowPhase`, `WorkflowCondition`, `V3`–`V5`) exists; organizational department relationships do not. |
| 9 | Attribute-based authorization scopes (`TenantUserRole.departmentId` & beyond) | `PARTIALLY_SUPPORTED` | `TenantUserRole.departmentId` (`TenantUserRole.java:30`, `V9`) **exists in DB only** and is **not enforced at runtime**. `JwtAuthenticationFilter.java:50-60` and `AuthService.resolvePermissions()` (`AuthService.java:416-431`) union permissions globally; services (`InvitationService:86-91`, `WorkflowRuntimeService:161,230,830`) check `TenantUser.primaryDepartmentId`. Scopes `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `RESOURCE`, `ASSIGNED_ONLY` are `NOT_SUPPORTED`. |
| 10 | Document storage & malware scanning (`UPLOADED -> QUARANTINED -> SCANNING -> CLEAN / REJECTED`) | `PARTIALLY_SUPPORTED` | `AttachmentService.java:29-119`, `ScanStatus.java:3-5` (`PENDING`, `CLEAN`, `INFECTED`), `V6:68-81`. Metadata-only (`opaqueStorageKey`); tied to `workflow_instances(id) NOT NULL`; no binary upload, no object storage, no scanner adapter, no text parser. |
| 11 | Asynchronous job execution & AI Blueprint engine | `NOT_SUPPORTED` | Verified 0 occurrences of `@Async`, `@Scheduled`, `@EnableAsync`, `@EnableScheduling`, `CompletableFuture`, `TaskExecutor`, `ApplicationEventPublisher`, `@EventListener`, or `Executors.new*` in `apps/api/src/main/java`. `OutboxEvent` (`V6`) has no background worker. |
| 12 | Discovery Wizard, Core/Operational lifecycle (`NOT_STARTED`..`APPROVED`), & versioning | `NOT_SUPPORTED` | No `discovery_*` or `configuration_versions` tables, no Core gate on `InvitationService.invite()`, and no `LEGACY_GRANDFATHERED` backfill. |

---

## 2. Architecture Conflicts

| # | Conflict | Impact | Recommended Resolution | Affected Modules | Tests Required |
|---|---|---|---|---|---|
| **C-1** | `TenantUser.primaryDepartmentId` vs. `TenantUserRole.departmentId` | Custom roles assigned to a specific `departmentId` via `RbacController` are ignored at runtime; enforcement falls back to `primaryDepartmentId`. | Enforce `TenantUserRole` scope attributes via centralized `AuthorizationScopeEvaluator`; keep `primaryDepartmentId` strictly for organizational membership. | `identity`, `organization`, `workflowruntime` | Cross-department role-scope authorization tests |
| **C-2** | Global permission union vs. scoped authorization | `AuthService.resolvePermissions()` unions permissions across all roles without scope binding, risking unintended privilege leakage across departments/units. | Keep JWT/SecurityContext authorities for coarse endpoint gating only; evaluate `(permissionCode, boundScope, targetResourceAttributes)` per request in `AuthorizationScopeEvaluator`. | `identity`, `sharedkernel` | Scoped permission denial tests (`403`) |
| **C-3** | Mandatory `invitations.department_id` / `team_id` (`V2`) vs. flat orgs | PostgreSQL `NOT NULL` rejects invitations in organizations without departments/teams (`OD-1`). | Future migration making `invitations.department_id` & `team_id` nullable; backend enforces org-config rules (`hasDepartments`, `hasTeams`) without creating artificial `"General"`/`"Default"` units. | `organization`, `V2` -> future migration | Flat-org vs. dept-org invitation integration tests |
| **C-4** | `MembershipHistory` (`V2`) when dept/team are absent | `InvitationService.acceptInvitation()` (`lines 163-167`) unconditionally inserts `MembershipHistory` with `NOT NULL` `department_id`/`team_id`. | Allow nullable `department_id`/`team_id` in `membership_history` (or record membership history only when org units are assigned) alongside `OD-1`. | `organization` | Flat-org invitation acceptance test |
| **C-5** | Workflow task assignment/visibility in flat orgs | `workflow_tasks.target_department_id` (`V4:40`) is already nullable, **but** `DeptManagerDashboard` / `listQueuedTasks` (`WorkflowRuntimeService:161,175`) filter by `primaryDepartmentId`. | Support `ORG` / `TEAM` / `ASSIGNED_ONLY` queue routing when `targetDepartmentId` is null (`OD-1`). | `workflowruntime`, `dashboards` | Flat-org workflow submit, claim, & complete test |
| **C-6** | Designation vs. Role vs. Employee Category | Conflating HR titles (`Designation`) with RBAC `Role` causes privilege creep when titles change. | Model `designations` and `employee_categories` separately from `roles` and `tenant_user_roles`; never derive `GrantedAuthority` from designation. | `organization`, `identity` | Negative test: designation change never alters permissions |
| **C-7** | Department dependencies vs. workflow routing | Coupling org dependency graphs directly to `workflow_phases` breaks independent process modeling. | Keep `department_relationships` (upstream/downstream/handoff/collaboration + cycle check) separate from `workflow_phases`/`workflow_conditions`. | `organization`, `workflowdefinition` | Cycle detection & independent workflow routing tests |
| **C-8** | Attachment metadata (`V6`) vs. secure document ingestion | `attachments.instance_id NOT NULL` (`V6:72`) and metadata-only `AttachmentService` cannot store/scan/parse Discovery policy docs. | Create dedicated `discovery_documents` + `DocumentStorageAdapter` + quarantine/malware scan pipeline. | `organizationdiscovery`, `attachments` | Quarantine block, infected rejection, & clean extraction tests |
| **C-9** | Legacy `ACTIVE` orgs vs. new Discovery setup gate | Enabling a `CORE == APPROVED` gate on `InvitationService.invite()` would lock out existing `ACTIVE` tenants. | Backfill pre-existing `ACTIVE` orgs (with existing depts/users) as `LEGACY_GRANDFATHERED` (`OD-5`), distinct from `ADMIN_APPROVED` and `MANUAL`. | `organizationdiscovery`, `organization`, `audit` | Legacy tenant backfill & new pending-org gate tests |

---

## 3. Security Architecture: Centralized `AuthorizationScopeEvaluator`

Runtime authorization must **never** assume a database scope field (`TenantUserRole.departmentId`) is enforced merely because it exists, nor rely on frontend or controller visibility alone. Introduce a centralized `AuthorizationScopeEvaluator` enforced across all service and resource access paths:

1. **Global JWT Authorities vs. Resource-Level Authorization:**
   - `JwtAuthenticationFilter` populates `SecurityContextHolder` with `SCOPE_TENANT`, `roleCode`s, and resolved `permissionCode`s for **coarse endpoint-level gating** (`@PreAuthorize`).
   - Because `AuthService.resolvePermissions()` unions permissions globally across a user's roles, **coarse JWT authorities alone are insufficient** for scoped resources. Every resource-level service operation must call `AuthorizationScopeEvaluator.requireAccess(principal, requiredPermission, targetResource)`.
2. **Tenant Ownership Verification:**
   - Derive `tenantId` solely from `TenantContext.requireTenantId()` (JWT-backed, never client headers/query/body).
   - Verify `targetResource.tenantId.equals(principal.tenantId())` before any scope evaluation; cross-tenant probes return non-disclosing `404 Not Found`.
3. **Multiple Role Assignments & Scope-Bound Permission Evaluation:**
   - Load all `TenantUserRole` assignments for `(tenantId, principal.actorId())`.
   - For each assignment, resolve the `Role`'s granted permissions and bound scope (`scopeType` + scope attribute such as `departmentId`, and future `teamId`, `branchId`, `businessUnitId`).
   - Authorization succeeds **only if at least one active `TenantUserRole` assignment** both (a) grants `requiredPermission` **and** (b) has a bound scope that covers the target resource's resolved organizational attributes. A permission granted by Role A in Department X **never** authorizes access to a resource in Department Y.
4. **Target Resource Organizational Attribute Resolution:**
   - Resolve target resource attributes (`tenantId`, `departmentId`, `teamId`, `branchId`, `businessUnitId`, `requesterId`, `assigneeId`) exclusively from persisted database entities on the server—never from client-supplied request parameters.
5. **Resource Ownership & Assignment:**
   - Support `ASSIGNED_ONLY` / requester ownership checks (e.g., `WorkflowInstance.requesterId`, `WorkflowTask.assigneeId`) inside `AuthorizationScopeEvaluator`.
6. **Deny-by-Default Behavior & Validated Membership Data:**
   - If the required scope information on either the `TenantUserRole` assignment or the target resource is missing/unresolvable (except explicit `ORGANIZATION`-wide admin roles), deny access by default (`AccessDeniedException` -> `403 Forbidden`).
   - Authorization must use **persisted and validated membership data** (never client-supplied department/team parameters); a `null` `primaryDepartmentId` must never grant organization-wide access to a department manager, and department-manager queries must deny access when the manager lacks a valid department assignment.
7. **Platform vs. Tenant Separation & Permission Changes (`OD-6`):**
   - Preserve `SCOPE_PLATFORM` (`ROLE_PLATFORM_SUPER_ADMIN`) vs. `SCOPE_TENANT` separation (`SecurityConfig`, `RoleConstants`).
   - Role-permission updates must display separate **added** / **removed** diffs, require explicit confirmation before expanding privileges, and immediately enforce revocations via `TenantUser.bumpTokenVersion()` + `IdentityUserService.revokeAllRefreshTokensForUser()` + `ROLE_PERMISSIONS_UPDATED` audit events.

---

## 4. Configuration Provenance Separation

To avoid overloading a single enum with unrelated concepts, separate configuration provenance into three distinct attributes:

| Concept | Applies To | Allowed Values | Meaning |
|---|---|---|---|
| **Configuration Origin** (`configuration_origin`) | `ConfigurationVersion` | `ADMIN_APPROVED`, `LEGACY_GRANDFATHERED`, `MANUAL` | How the published configuration came into effect (`ADMIN_APPROVED` = approved via Discovery Wizard/Blueprint review; `LEGACY_GRANDFATHERED` = pre-existing `ACTIVE` tenant backfilled on upgrade; `MANUAL` = direct admin configuration without AI proposal). |
| **Analysis Source** (`analysis_source`) | Blueprint Item | `EXPLICIT_ANSWER`, `DOCUMENT_EXTRACTED`, `AI_INFERRED`, `RULE_BASED_FALLBACK` | Where a proposed item originated during Discovery (`RULE_BASED_FALLBACK` is deterministic and never labelled AI-generated). |
| **Review Status** (`review_status`) | Blueprint Item | `PENDING_REVIEW`, `NEEDS_CLARIFICATION`, `ACCEPTED`, `MODIFIED`, `REJECTED` | Human review disposition of a proposed item (`NEEDS_CLARIFICATION` is a review state, never an analysis source; draft proposal batch state is `AI_PROPOSED`). |
| **Version Lifecycle Status** (`status`) | `ConfigurationVersion` | `NOT_STARTED`, `IN_PROGRESS`, `PENDING_REVIEW`, `CHANGES_REQUESTED`, `APPROVED` | Publication lifecycle state of a configuration version. |

---

## 5. Database, Migration Strategy & Acceptance Criteria

- **Authoritative Verification Target:** All future Flyway migrations and constraints must be verified against **real PostgreSQL 16** (following the `PostgresV12MigrationVerificationTest` pattern) as the authoritative test target—H2 compatibility mode alone is insufficient for PostgreSQL-specific constraints and FKs.
- **No destructive migrations & no artificial `"General"`/`"Default"` units (`OD-1`).**
- **Flat-Org & Membership History Compatibility:** Additive migration altering `invitations.department_id`, `invitations.team_id`, `membership_history.department_id`, and `membership_history.team_id` to nullable, paired with backend org-config enforcement (`hasDepartments`, `hasTeams`) and FK/parent-child checks whenever non-null IDs are supplied.
- **Workflow Task Visibility & Assignment:** `workflow_tasks.target_department_id` (`V4:40`) is already nullable; extend queue/visibility queries cleanly for flat orgs (`ORG` / `ASSIGNED_ONLY`) without breaking `DeptManager` department queues.
- **Primary Department & Team Membership Integrity (`C-3` Verified & Validated Combinations):**
  - `TenantUser.primary_department_id` and `TenantUser.primary_team_id` were both introduced in **`V1__phase1_tenant_identity_audit.sql` (lines 38–39)** and mapped in `TenantUser.java` (lines 46–50).
  - Both columns are **nullable `UUID`s** and have **no database-level `FOREIGN KEY` constraints** on `tenant_users` (because `departments` and `teams` were introduced later in `V2`). No migration in `V2`–`V13` alters these two columns.
  - Valid V1 single-primary membership combinations (enforced on write in `OrganizationStructureService`, `InvitationService`, and `EmployeeLifecycleService` using persisted, tenant-scoped entities):

| Primary Department | Primary Team | Expected Result |
|---|---|---|
| `NULL` | `NULL` | **Valid** — flat organization (`OD-1`) |
| Present | `NULL` | **Valid** — department without team |
| Present | Matching team | **Valid** — team belongs to selected department (`team.departmentId == departmentId` in same tenant) |
| `NULL` | Present | **Invalid** — team without department is rejected |
| Present | Team from another department | **Invalid** — cross-department team mismatch is rejected |

  - Authorization must use **persisted and validated membership data**; a `NULL` `primary_department_id` must **never** accidentally grant organization-wide access to a department manager, and department-manager queries (`WorkflowRuntimeService`, `InvitationService`) must deny access when the manager has no valid department assignment.
- **Locations Decision (`C-1` — Included in M1 with Composite Tenant-Consistent FKs):**
  - `locations` is **explicitly included in M1** alongside `business_units` and `branches` so `BRANCH` and `LOCATION` scopes in `AuthorizationScopeEvaluator` have their backing entities immediately after M1.
  - Independent foreign keys (such as `REFERENCES branches(id)` alone) do **not** guarantee tenant isolation. Therefore, parent tables referenced across tenant-scoped structures (`organizations`, `branches`, `departments`, etc.) must define a composite unique key `UNIQUE (tenant_id, id)`.
  - **Proposed `locations` schema:** `id UUID PRIMARY KEY`, `tenant_id UUID NOT NULL`, `organization_id UUID NOT NULL`, `branch_id UUID NULL` (optional parent-child link), `code VARCHAR(64) NOT NULL`, `name VARCHAR(200) NOT NULL`, `address_line VARCHAR(255)`, `city VARCHAR(120)`, `country VARCHAR(100)`, `timezone VARCHAR(64)`, `status VARCHAR(32) NOT NULL`, `created_at`, `updated_at`, with:
    - `CONSTRAINT fk_locations_org_tenant FOREIGN KEY (tenant_id, organization_id) REFERENCES organizations(tenant_id, id)` (prevents pointing a location's organization/tenant link to a different tenant),
    - `CONSTRAINT fk_locations_branch_tenant FOREIGN KEY (tenant_id, branch_id) REFERENCES branches(tenant_id, id)` (PostgreSQL `MATCH SIMPLE` permits `branch_id IS NULL` while rejecting any non-null `branch_id` belonging to another tenant),
    - `CONSTRAINT uq_locations_tenant_code UNIQUE (tenant_id, code)`.
- **Tenant-Scoped FKs & Domain-Specific Uniqueness:** All new tables must enforce `tenant_id UUID NOT NULL REFERENCES organizations(tenant_id)` (and `UNIQUE (tenant_id, id)` where referenced by composite tenant FKs). Uniqueness constraints must be **domain-specific** rather than forcing unnecessary `code` columns onto non-coded tables:
  - **Coded organizational entities** (`business_units`, `branches`, `locations`, `employee_categories`, `designations`): `UNIQUE (tenant_id, code)`.
  - **`department_relationships`:** `UNIQUE (tenant_id, source_department_id, target_department_id, relationship_type)` (plus non-self-loop and cycle detection).
  - **`discovery_sessions`:** `UNIQUE (tenant_id, id)` / `UNIQUE (tenant_id, session_key)` (or active-session uniqueness per tenant).
  - **`discovery_answers`:** `UNIQUE (tenant_id, session_id, question_key)`.
  - **`discovery_documents`:** `UNIQUE (tenant_id, id)` / `UNIQUE (tenant_id, storage_key)`.
  - **`blueprint_analysis_jobs`:** `UNIQUE (tenant_id, idempotency_key)` (plus active-job uniqueness per `(tenant_id, session_id)` where applicable).
  - **`architecture_blueprints`:** `UNIQUE (tenant_id, configuration_version_id)` (or `(tenant_id, session_id, revision)`).
  - **`configuration_versions`:** `UNIQUE (tenant_id, configuration_scope, version_number)`.
- **Legacy Backfill & Provenance (`OD-5`):** Apply `LEGACY_GRANDFATHERED` (`source = 'MIGRATION_BACKFILL'`) **only** to pre-existing `ACTIVE` organizations with existing `departments` or `tenant_users`; never backfill `PENDING_ACTIVATION` organizations.
- **Migration Recovery Strategy:** Mandatory pre-migration `pg_dump -Fc` backup verified via `pg_restore -l`, forward-only additive Flyway migrations (never editing applied migrations), and explicit rollback/forward-fix runbooks.

---

## 6. Secure Document & Durable AI Pipeline

Verified across `apps/api/src/main/java`: **no asynchronous processing infrastructure exists today** (0 `@Async`, `@Scheduled`, `CompletableFuture`, `TaskExecutor`, `ApplicationEventPublisher`, `@EventListener`, or `Executors.new*` usages). Therefore, **prefer a DB-backed durable job mechanism** (`blueprint_analysis_jobs` table + bounded worker/poller) unless a justified external queue architecture is selected.

```text
Upload → Quarantine → Malware Scan → Clean → Safe Extraction → AI Analysis → Schema Validation → Blueprint Proposal
```

1. **Upload & Tenant Isolation:** Authenticated `ROLE_TENANT_ORG_ADMIN` uploads to `discovery_documents` (`tenant_id` from `TenantContext`).
2. **File Signature & Size Verification:** Validate both MIME type and magic-byte file signature (PDF, DOCX, XLSX/CSV, PNG/JPG) with strict size caps (10 MB/file, per-session quota).
3. **Quarantine & Malware Scanner State Machine (`C-6`):**
   - Persist uploaded files to an isolated quarantine prefix (`QUARANTINED`) and distinguish **operational scanning failures** from **security rejections**:
     - `QUARANTINED`: file is awaiting a trusted scan verdict.
     - `SCAN_RETRY_PENDING`: scanner operation failed temporarily and a bounded retry is scheduled.
     - `SCAN_FAILED`: scanner could not provide a valid verdict after retry exhaustion or a terminal operational failure.
     - `REJECTED`: scanner or validation positively identified malware, invalid content, or a policy violation.
     - `CLEAN`: trusted scanner verdict confirms the file is safe for the next permitted processing stage.
   - **Explicit State Transitions:**
     - `UPLOADED` (signature/size check passes) → `QUARANTINED` (or `REJECTED` immediately on magic-byte/size/policy violation).
     - `QUARANTINED` → `SCANNING` → `CLEAN` | `REJECTED` | `SCAN_RETRY_PENDING` (transient error within retry bound) | `SCAN_FAILED` (terminal error or invalid verdict).
     - `SCAN_RETRY_PENDING` → `SCANNING` (bounded retry attempt) → `CLEAN` | `REJECTED` | `SCAN_FAILED` (retry exhaustion).
     - `SCAN_FAILED` files remain quarantined/inaccessible to extraction and AI processing (only explicit admin-initiated re-scan `SCAN_FAILED -> QUARANTINED` or re-upload may re-enter scanning); `REJECTED` files are blocked/purged and never proceed.
   - **Mandatory Security Rules:**
     1. Scanner unavailable, timeout, connection failure, internal error, or invalid/malformed verdict must **never** result in `CLEAN`.
     2. Retry count and retry policy must be **bounded** (`scan_attempt_count` / `max_scan_attempts`).
     3. `SCAN_FAILED` files remain quarantined and inaccessible to extraction and AI processing.
     4. `REJECTED` files cannot proceed to extraction or AI analysis.
     5. Only a valid trusted `CLEAN` verdict permits moving to clean storage and entering text extraction.
     6. Record scanner result, `failure_reason`, `scan_attempt_count`, scan timestamps, and `AuditEvent` entries for every transition.
     7. Organization Admin UI must clearly distinguish operational failure (`SCAN_FAILED` / `SCAN_RETRY_PENDING`) from security rejection (`REJECTED`).
4. **Safe Extraction:** Parse text in memory with parser limits (max pages/chars/zip-bomb ratio limits for DOCX/XLSX) only when `scanStatus == CLEAN`.
5. **Durable Asynchronous Job Processing (`OD-3`):**
   - Persistent `blueprint_analysis_jobs` table with states: `PENDING`, `PROCESSING`, `COMPLETED`, `FAILED`, `CANCELLED`.
   - **Idempotency & deduplication:** Idempotency key / active-job uniqueness per `(tenantId, discoverySessionId)`.
   - **Bounded retries & stuck-job recovery:** `attempt_count` / `max_attempts`, `locked_at` / `heartbeat_at` lease timeout so crashed/restarted workers recover stuck `PROCESSING` jobs cleanly on restart.
   - **Cancellation & failure tracking:** Explicit `CANCELLED` support, sanitized `failure_reason`, and `AuditEvent` logging for job lifecycle transitions.
6. **AI Security Controls (Untrusted Input Model):**
   - Treat all uploaded documents and questionnaire free-text as **untrusted input**; data delimiters are **only a defense-in-depth measure and do not eliminate prompt injection**.
   - Provide **zero direct database write or permission assignment tools** to the AI analyzer.
   - Enforce **strict JSON schema validation** and **fail-closed platform `permissions` allowlist validation** (`permissions` table): if the AI output contains any unknown permission code, platform-level authority (`ROLE_PLATFORM_*`), or reserved system code (`RESERVED_SYSTEM_CODES`), **fail proposal validation with a sanitized validation error** rather than silently stripping invalid entries and persisting a partially valid proposal (`C-4`).
   - Separate AI analysis (`AI_PROPOSED` / `RULE_BASED_FALLBACK`) from human review (`OD-2`) and configuration publication (`ADMIN_APPROVED`), requiring explicit human review of privilege expansions.
7. **Retention & Auditability:** Configurable retention for raw/extracted artifacts; emit `AuditEvent` on upload, scan result, job lifecycle, and approval.

---

## 7. Revised Implementation Roadmap (`M0`–`M5`)

**Verified Test Baseline:** Latest offline Maven test run (`mvn.cmd -B -o -f "apps\api\pom.xml" clean test`, H2 `test` profile) recorded **63 total tests: 60 passed, 0 failed, 3 environment-gated skipped** (`PostgresConcurrentTaskClaimTest`, `PostgresV12MigrationVerificationTest`, `RealSmtpPasswordResetVerificationTest`).

| Milestone | Scope & Deliverables | Key Dependencies | Risks | Acceptance Criteria |
|---|---|---|---|---|
| **M0: Security Baseline** | Establish **existing Department-scope enforcement first** via `AuthorizationScopeEvaluator` (`TenantUserRole.departmentId`), dynamic `GET /api/rbac/roles` in `OrgAdminDashboard.tsx`, and permission-change diff/invalidation hooks (`OD-6`). | Existing `V9`–`V11`, `RbacService` | Regression in existing tenant/dept checks | Verified baseline (`60` H2 tests) passes without regression + new unit/integration tests for `TenantUserRole.departmentId` enforcement, deny-by-default (including dept-manager denial when `primaryDepartmentId` is `NULL`), and `tokenVersion`/refresh-token revocation. |
| **M1: Org Model & DB Compatibility** | Nullable `invitations`/`membership_history` FKs (`OD-1`), `business_units`, `branches`, `locations` (composite tenant-consistent FKs `(tenant_id, organization_id)` and optional `(tenant_id, branch_id)`, `UNIQUE (tenant_id, code)`), `employee_categories`, `designations`, `department_relationships` (cycle check), membership-combination & org-config validation, and **extending `AuthorizationScopeEvaluator` to new scopes** (`TEAM`, `BRANCH`, `LOCATION`, `BUSINESS_UNIT`, etc.) only after these org structures exist (`C-1`). | M0 | Flat-org edge cases in `MembershipHistory` & workflow queues | Real PostgreSQL 16 migration tests verify existing data preservation, domain-specific tenant-scoped uniqueness, composite FK integrity (valid same-tenant location/branch, cross-tenant branch rejection, cross-tenant org rejection, invalid tenant-resource combinations), all 5 `primary_department_id`/`primary_team_id` membership combinations, flat-org invitation/acceptance, and workflow task visibility. |
| **M2: Discovery Foundation & Lifecycle** | `organizationdiscovery` module, `discovery_sessions`, `discovery_answers`, `configuration_versions`, `LEGACY_GRANDFATHERED` backfill (`OD-5`), Wizard Draft APIs + UI. | M1 | Legacy org regression | Real PostgreSQL backfill test confirms `ACTIVE` legacy orgs are `LEGACY_GRANDFATHERED` while `PENDING_ACTIVATION` orgs start in `NOT_STARTED`. |
| **M3: Secure Document Ingestion** | `discovery_documents`, `DocumentStorageAdapter`, magic-byte/size checks, explicit scanner state machine (`QUARANTINED -> SCANNING -> CLEAN / SCAN_RETRY_PENDING / SCAN_FAILED / REJECTED`) with bounded retries, audit/telemetry fields, and safe text extraction. | M2 | Parser DoS / zip-bomb / malware bypass / scanner outage | Successful (`CLEAN`) and failed scanner paths tested: infected/malformed/oversized files `REJECTED`; scanner unavailable/timeout/invalid verdict/retry exhaustion transitions to `SCAN_FAILED` (never `CLEAN`), blocks extraction/AI, and distinguishes operational failure vs. security rejection in UI/API; cross-tenant access returns `404`. |
| **M4: AI Blueprint Engine** | DB-backed durable `blueprint_analysis_jobs` (`PENDING`..`CANCELLED` with lease recovery & retries), `BlueprintAnalyzer` + `RULE_BASED_FALLBACK`, strict JSON schema & fail-closed permission allowlist validator. | M3 | LLM latency / prompt injection | Invalid schemas and unknown/platform/reserved permissions fail proposal validation closed (`C-4`, never silently stripped); fallback labelled `RULE_BASED_FALLBACK`; restart recovery test passes. |
| **M5: Review, Approval, Publication & Invitation Gate** | Blueprint review UI, conflict/clarification resolution (`OD-2`), transactional Core materialization, `InvitationService` `CORE == APPROVED` gate, `vN+1` permission diff & session invalidation (`OD-6`). | M1, M2, M4 | Partial materialization on failure | Core approval atomically materializes org/roles; unapproved new orgs receive `409` on invite; PostgreSQL integration tests pass. |

---

## 8. Proposed Architecture Decision Records (`AD-01` – `AD-11`)

> All ADRs below are **`PROPOSED FOR PRODUCT OWNER APPROVAL`**.

### AD-01 — Central Authorization Enforcement (`AuthorizationScopeEvaluator`)
- **Context:** `TenantUserRole.departmentId` exists in `V9` but runtime checks use `TenantUser.primaryDepartmentId` and global permission unions.
- **Problem:** Scoped role assignments are not enforced consistently across service and resource access paths.
- **Options Considered:** (A) Keep ad-hoc `primaryDepartmentId` checks; (B) Introduce centralized `AuthorizationScopeEvaluator`.
- **Recommendation:** Option B (`AuthorizationScopeEvaluator`), starting with `Department` scope in M0 and extending to new scopes after M1.
- **Consequences:** Single deny-by-default scope gate; requires refactoring service authorization checks.
- **Dependencies:** `identity`, `sharedkernel`, `workflowruntime`, `organization`.
- **Tests:** Multi-role scope binding, missing-scope deny-by-default, and cross-department denial tests.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-02 — Flat Organization Support (`OD-1`)
- **Context:** `invitations` and `membership_history` (`V2`) enforce `NOT NULL` on `department_id` and `team_id`.
- **Problem:** Flat organizations cannot invite employees without departments/teams; PostgreSQL `NOT NULL` cannot be relaxed in Java alone.
- **Options Considered:** (A) Hidden `"General"`/`"Default"` units; (B) Nullable FKs in future migration + backend org-config enforcement.
- **Recommendation:** Option B.
- **Consequences:** Clean domain model without artificial units; requires handling null `departmentId`/`teamId` in `MembershipHistory` and queues.
- **Dependencies:** `organization`, `workflowruntime`, future PostgreSQL migration.
- **Tests:** Real PostgreSQL tests for flat-org invitation, acceptance, membership history, and workflow task visibility.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-03 — Configurable Organization Model
- **Context:** Tenants across Manufacturing, IT, Healthcare, etc. need optional `BusinessUnit`, `Branch`, `Location`, and `department_relationships`.
- **Problem:** Current schema only models `Department` and `Team` without organizational relationships.
- **Options Considered:** (A) Hardcoded industry templates; (B) Tenant-configurable optional structures + separate `department_relationships`.
- **Recommendation:** Option B.
- **Consequences:** 100% industry-independent; requires cycle detection on relationships.
- **Dependencies:** `organization`, `organizationdiscovery`.
- **Tests:** Cross-industry scenario tests + circular dependency rejection tests.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-04 — Designation and Role Separation
- **Context:** Tenants need job titles (`Designation`) and employment types (`EmployeeCategory`).
- **Problem:** Coupling HR titles to RBAC roles causes unintended privilege escalation.
- **Options Considered:** (A) Map designation directly to permissions; (B) Separate `designations` from `roles` and `tenant_user_roles`.
- **Recommendation:** Option B.
- **Consequences:** Changing a user's HR title never silently alters system permissions.
- **Dependencies:** `organization`, `identity`.
- **Tests:** Negative test verifying designation updates do not change `AuthService.resolvePermissions()`.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-05 — Discovery Lifecycle and Versioning
- **Context:** Onboarding needs guided setup without blocking operational workflow refinement indefinitely.
- **Problem:** A single monolithic setup state would block employee onboarding on workflow authoring.
- **Options Considered:** (A) Single setup state; (B) Split `CORE` (gates invitations) vs. `OPERATIONAL` (non-blocking), with `NOT_STARTED`..`APPROVED` and immutable versions.
- **Recommendation:** Option B.
- **Consequences:** Fast onboarding after Core approval; clean version audit trail.
- **Dependencies:** `organizationdiscovery`, `organization`, `audit`.
- **Tests:** State-transition tests, Core gate `409` before approval, `v1` immutability on `v2` draft.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-06 — Secure Document Ingestion
- **Context:** `AttachmentService` (`V6`) is metadata-only and tied to `workflow_instances(id)`.
- **Problem:** Discovery requires storing and parsing untrusted policy documents safely.
- **Options Considered:** (A) Reuse `attachments` with nullable `instance_id`; (B) Dedicated `discovery_documents` + `DocumentStorageAdapter` + explicit scanner state machine (`QUARANTINED`, `SCAN_RETRY_PENDING`, `SCAN_FAILED`, `REJECTED`, `CLEAN`).
- **Recommendation:** Option B.
- **Consequences:** Isolates policy docs from runtime workflow attachments; requires scanner & parser adapters; guarantees fail-closed quarantine on scanner outage, timeout, error, invalid verdict, or retry exhaustion (`C-6`), and separates operational failures (`SCAN_FAILED`) from security rejections (`REJECTED`).
- **Dependencies:** `organizationdiscovery`, `sharedkernel`, `audit`.
- **Tests:** Successful `CLEAN` scan & extraction test, magic-byte mismatch `REJECTED` test, infected-file `REJECTED` quarantine block, bounded retry (`SCAN_RETRY_PENDING`) recovery & exhaustion (`SCAN_FAILED`) test, scanner unavailable/timeout/invalid-verdict `SCAN_FAILED` block & audit test, parser size-limit test.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-07 — AI Proposal-Only Architecture (`OD-3`)
- **Context:** No async job runner or AI client exists today.
- **Problem:** AI hallucinations or prompt injection could propose invalid/privileged permissions or block HTTP threads.
- **Options Considered:** (A) Synchronous AI call; (B) DB-backed durable async `BlueprintAnalyzer` (`PENDING`..`CANCELLED`) + strict schema/fail-closed allowlist validation + `RULE_BASED_FALLBACK` label.
- **Recommendation:** Option B.
- **Consequences:** Resilient, restart-recoverable, vendor-agnostic, offline-testable; never auto-activates permissions; unknown/platform/reserved permissions fail proposal validation closed with a sanitized reason (`C-4`).
- **Dependencies:** `organizationdiscovery`, `identity` (`PermissionRepository`).
- **Tests:** Fail-closed invalid/platform/reserved-permission proposal rejection test, duplicate-job deduplication test, stuck-job recovery test, fallback labelling test.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-08 — Human Approval and Publication (`OD-2`)
- **Context:** Newly activated organizations have only one `ROLE_TENANT_ORG_ADMIN`.
- **Problem:** Requiring a second admin to approve Core configuration would deadlock onboarding.
- **Options Considered:** (A) Require Platform Super Admin approval; (B) Designated Org Admin approves after mandatory review of `AI_INFERRED`, clarifications, conflicts, and permissions/scopes.
- **Recommendation:** Option B.
- **Consequences:** Preserves tenant autonomy and zero onboarding deadlock with full audit trail.
- **Dependencies:** `organizationdiscovery`, `organization`, `identity`, `audit`.
- **Tests:** Approval blocked while `NEEDS_CLARIFICATION` or blocking conflict remains; transactional materialization test.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-09 — Legacy Organization Compatibility (`OD-5`)
- **Context:** Existing `ACTIVE` organizations predate the Discovery Wizard.
- **Problem:** Enforcing a `CORE == APPROVED` gate without backfill would break existing tenants.
- **Options Considered:** (A) Force existing orgs through Wizard; (B) Backfill pre-existing `ACTIVE` orgs (with depts/users) as `LEGACY_GRANDFATHERED` with migration provenance.
- **Recommendation:** Option B.
- **Consequences:** Zero disruption to legacy tenants without falsely claiming Wizard completion.
- **Dependencies:** `organizationdiscovery`, `organization`, future PostgreSQL migration.
- **Tests:** Real PostgreSQL backfill test verifying `ACTIVE` legacy orgs can invite while `PENDING_ACTIVATION` orgs are not backfilled.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-10 — Permission Change Diff and Session Invalidation (`OD-6`)
- **Context:** Updating custom role permissions in `vN+1` affects active users.
- **Problem:** Silent privilege expansion or delayed revocation creates security exposure.
- **Options Considered:** (A) Mutate `role_permissions` silently; (B) Separate added/removed permission diff, explicit expansion confirmation, immediate revocation via `tokenVersion` bump + `RefreshToken` revocation + audit event.
- **Recommendation:** Option B.
- **Consequences:** Immediate enforcement of revocations and zero silent privilege creep.
- **Dependencies:** `identity`, `organizationdiscovery`, `audit`.
- **Tests:** Integration test verifying revoked permission is rejected on next request and old refresh token fails.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.

### AD-11 — Single Primary Membership for V1 (`OD-4`)
- **Context:** `TenantUser` (`V1`/`V2`) stores a single `primary_department_id` and `primary_team_id` (both nullable `UUID`s without DB-level FK constraints), while organizations may contain multiple Departments, Teams, Branches, Locations, and Business Units.
- **Problem:** Supporting many-to-many employee memberships immediately would destabilize Phase 4–7 queue/visibility logic and delay V1 delivery.
- **Options Considered:** (A) Implement many-to-many `tenant_user_memberships` in V1; (B) Retain one primary Department and one primary Team per employee in V1 (optional/nullable for flat orgs per `OD-1`), keeping membership modeling extensible and separate from role assignments.
- **Recommendation:** Option B (Single primary membership in V1; defer multi-unit membership to a future phase; mark mandatory multi-unit employee membership as **`UNSUPPORTED_IN_V1`** and **block approval/publication** of an incompatible configuration unless an explicitly authorized, governed exception is approved (`C-2`)).
- **Consequences:** Multiple organizational units do not imply multiple employee memberships in V1; Phase 4–7 runtime behavior remains stable while leaving a clean extension path for future `tenant_user_memberships`. Merely collecting an ordinary Organization Admin acknowledgment does **not** bypass the `UNSUPPORTED_IN_V1` block.
- **Exception Governance (`AD-11` Policy):**
  1. **Approval Authority:** Only the **Product Owner** (with Platform Security / Architecture Lead sign-off) may approve a V1 exception — never an ordinary Organization Admin acknowledgment.
  2. **Capability Covered:** Covers only waiving the Core publication block when Discovery declares `emp_multi_unit_membership = true` (mandatory), allowing Core publication under V1 single-primary-membership rules with documented compensating controls.
  3. **Scope:** Strictly **tenant-specific** (`tenant_id` + `configuration_version_id`), never platform-wide.
  4. **Justification & Impact Assessment:** Requires written business justification and documented impact assessment across `WorkflowRuntime` queues, `AuthorizationScopeEvaluator`, and reporting.
  5. **Audit Record:** Mandatory persisted record with `exception_id`, `tenant_id`, `approver`, `approved_at`, `decision`, `justification`, and `AuditEvent`.
  6. **Time-Bound & Expiry:** Mandatory `expires_at` / review date; expired exceptions require formal renewal or block subsequent `vN+1` publications.
  7. **Still Unsupported After Exception:** Many-to-many `tenant_user_memberships` storage, multi-department/multi-team employee assignment on `TenantUser`, and multi-unit-membership-based workflow routing remain **unsupported in V1** even when an exception is granted.
- **Dependencies:** `organization`, `identity`, `workflowruntime`, `organizationdiscovery`, `audit`.
- **Tests:** All 5 `primary_department_id`/`primary_team_id` membership-combination tests, dept-manager `NULL`-department denial test, publication-block test verifying `emp_multi_unit_membership = true` is flagged `UNSUPPORTED_IN_V1` and blocked even with Admin acknowledgment, and exception-governance test verifying only an unexpired, Product-Owner-authorized, tenant-scoped exception unblocks publication while multi-unit runtime assignment remains disabled.
- **Approval Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`.
