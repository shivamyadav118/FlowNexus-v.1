# 14 — HLD Technical Validation & Architecture Verification

**Status:** `PROPOSED FOR PRODUCT OWNER REVIEW` (Read-Only Audit & Technical Validation — Not Implemented)  
**Target Repository:** `E:\Nexora v.1` (`apps/api`, `apps/web`, `infra/`, Flyway `V1`–`V13`)  
**Reference Baseline:** Reports `01`–`13` under `docs/architecture/organization-discovery/` (treated as unapproved assessment/design references, not implemented specs)  
**Target Database Baseline:** PostgreSQL 16 (`infra/docker-compose.yml:3`, `postgres:16-alpine`)

---

## 1. Executive Summary

FlowNexus currently implements a **functional, security-aware Modular Monolith** (Java 21, Spring Boot 3.3.5, Spring Security, JPA, Flyway `V1`–`V13`, PostgreSQL, React 18/TypeScript/Vite) with strong **coarse tenant isolation**, **platform vs. tenant authentication separation**, **JWT + rotating refresh-token security**, **append-only audit logging**, and **version-pinned workflow execution**.

However, technical validation against the proposed High-Level Design (HLD) reveals **critical architectural gaps** that must be resolved before Low-Level Design (LLD) or implementation of Organization Discovery and dynamic enterprise configuration:

1. **Authorization Is Globally Unioned, Not Scope-Bound:** `TenantUserRole.departmentId` exists in `V9` (`TenantUserRole.java:30–31`) but is **ignored** by `AuthService.resolvePermissions()` (`AuthService.java:416–449`) and `JwtAuthenticationFilter` (`JwtAuthenticationFilter.java:54–59`). Authorization is checked ad-hoc via `TenantUser.primaryDepartmentId`, and **three concrete authorization gaps** exist today (`WorkflowDefinitionController`/`Service`, `OrganizationController.renameDepartment`, and `EmployeeController.listEmployees`/`listInvitations`).
2. **Database-Level Cross-Tenant Referential Integrity Is Incomplete:** Downstream tables use independent single-column FKs (`tenant_id -> organizations(tenant_id)` and `branch_id`/`department_id` -> `parent(id)`), which do **not** prevent cross-tenant parent references at the PostgreSQL layer. Composite `UNIQUE (tenant_id, id)` parent keys and composite FKs are required.
3. **Flat Organizations Are Blocked by `V2` Constraints & DTOs:** `invitations` and `membership_history` enforce `NOT NULL` on `department_id` and `team_id` (`V2:40–60`), and `InvitationService` neither validates `teamId` against `departmentId` nor sets `primaryMembership` on `acceptInvitation` (`InvitationService.java:131–178`).
4. **Zero Asynchronous, Object-Storage, Malware-Scanning, or AI Infrastructure Exists:** There are **0** occurrences of `@Async`, `@Scheduled`, `TaskExecutor`, `ExecutorService`, `CompletableFuture`, AI SDKs, or blob storage adapters. `OutboxEvent` (`V6`) and `SlaService` (`SlaController.java:49–56`) are manually triggered; `AttachmentService` (`AttachmentService.java:27–143`) is metadata-only.
5. **Module Coupling Requires Governance:** `ArchUnit` (`ModuleBoundaryTest.java`) blocks cross-module `infrastructure` imports, but **bidirectional coupling** exists between `platform` ↔ `identity` and `platform` → `organization`/`workflowruntime`/`notifications`, and `dashboards` depends directly on 6 modules' domain entities.

**Verdict:** Keep the **Modular Monolith** and **Shared PostgreSQL/Shared Schema** foundation (`HLD-01`, `HLD-02`), **modify** `HLD-03` through `HLD-10` to address the verified gaps above, and require explicit **Product Owner approval** on `HLD-01`–`HLD-10` (plus `OD-1`–`OD-6` / `AD-01`–`AD-11` from Report 13) before starting LLD on Discovery, AI, or Document Ingestion.

---

## 2. Scope and Methodology

- **Mode:** Strictly read-only inspection of `apps/api`, `apps/web`, `infra/docker-compose.yml`, Flyway migrations `V1`–`V13`, and `docs/architecture/organization-discovery/01`–`13`.
- **Evidence Standard:** Every current-state claim cites exact file paths, classes/methods, Flyway migrations, and line numbers observed in this session.
- **Discrepancy Rule:** Where prior assessment documents (including Report 13) differ from live source code, this report documents the **verified code behavior** explicitly.
- **Test Execution:** No tests, migrations, or containers were executed or modified during this audit.

---

## 3. Repository Architecture Overview

### Backend (`apps/api`)
- **Build & Stack (`apps/api/pom.xml:1–109`):** Java 21 (`L20`), Spring Boot `3.3.5` (`L8–9`), Spring Web, Spring Security, Spring Data JPA (`open-in-view: false`, `ddl-auto: validate` in `application.yml:9–11`), Validation, Mail, Flyway + `flyway-database-postgresql`, PostgreSQL runtime driver, JJWT `0.12.6`, H2 (test), ArchUnit `1.3.0` (`L93–98`).
- **Shared Kernel (`com.flownexus.sharedkernel`):**
  - `exception`: `GlobalExceptionHandler`, `RateLimitExceededException`, `ResourceNotFoundException`
  - `mail`: `EmailService`, `EmailTemplateService`, `MailConfiguration`, `MailProperties`
  - `security`: `AuthenticatedPrincipal`, `PrincipalScope`, `RoleConstants`, `TenantContext`
  - `web`: `CorrelationIdFilter`, `HealthController`
- **11 Domain Modules (`com.flownexus.modules.<module>`):** `attachments`, `audit`, `billing`, `dashboards`, `identity`, `notifications`, `organization`, `platform`, `sla`, `workflowdefinition`, `workflowruntime`.

### Frontend (`apps/web`)
- **Stack (`apps/web/package.json`):** React `18.3.1`, React Router DOM `7.18.7`, TypeScript `5.6.2`, Vite `5.4.10`.
- **Structure (`apps/web/src/`):**
  - `api/client.ts` (903 lines, typed fetch client + `ApiError`), `context/AuthContext.tsx` (in-memory token state + `hasAccess`), `components/DashboardLayout.tsx`, `components/ProtectedRoute.tsx`.
  - `pages/`: `LoginPage.tsx` (`/login`), `PlatformLoginPage.tsx` (`/platform/login`), `ActivateOrganizationPage.tsx` (`/activate-organization`), `VerifyEmailPage.tsx` (`/verify-email`), `SuperAdminDashboard.tsx` (`/platform/dashboard`), `OrgAdminDashboard.tsx` (`/dashboard/org-admin`), `DeptManagerDashboard.tsx` (`/dashboard/dept-manager`), `EmployeeDashboard.tsx` (`/dashboard/employee`).

---

## 4. Current System Architecture

- Single Spring Boot JAR (`FlowNexusApplication`) serving REST `/api/**` and `/api/platform/**` synchronously on servlet threads.
- Single PostgreSQL 16 instance (`infra/docker-compose.yml:1–20`) managed by Flyway (`classpath:db/migration` for `V1`–`V10`, `V12`–`V13`; `classpath:db/postgresql` for `V11`).
- React SPA (`apps/web`) communicating over JSON/HTTPS with Bearer JWT in memory and `HttpOnly; SameSite=Strict` `fn_refresh` cookie scoped to `/api/auth` (`AuthController.java:185–198`).
- **No** background worker process, **no** message broker, **no** object storage, **no** AV scanner, and **no** AI provider client exist today.

---

## 5. Proposed Target Architecture

- Retain the **Modular Monolith** core for transactional domain integrity (`identity`, `organization`, `workflowdefinition`, `workflowruntime`, `audit`, `platform`, `sla`, `notifications`) plus a new `organizationdiscovery` module.
- Add **centralized `AuthorizationScopeEvaluator`** enforcing `Tenant Boundary + Permission + Role Assignment Scope + Resource-Level Authorization`.
- Add **DB-backed durable async job runner** (`blueprint_analysis_jobs` + bounded poller/worker, deployable in-process or as a dedicated worker profile/container).
- Add **object storage adapter (`DocumentStorageAdapter`) + malware scanner state machine (`QUARANTINED -> SCANNING -> CLEAN / SCAN_RETRY_PENDING / SCAN_FAILED / REJECTED`) + safe in-memory text extraction**.
- Add **provider-agnostic `BlueprintAnalyzer`** with strict JSON schema & fail-closed `permissions` allowlist validation and `RULE_BASED_FALLBACK`.

---

## 6. Backend Module Boundaries

### Current Enforcement (`ModuleBoundaryTest.java`)
- `ModuleBoundaryTest` enforces two ArchUnit rules:
  1. No module may depend on another module's `infrastructure..` package.
  2. `domain..` packages may not depend on `api..` or `org.springframework.web..`.

### Verified Coupling & Boundary Violations (74 Cross-Module Imports)
- **Cyclic Dependency (`platform` ↔ `identity`):**
  - `identity` (`AuthController.java:4`, `AuthService.java:20–22`, `EmailVerificationService.java:9–10`, and 5 email sender classes) imports `PlatformOrganizationService`, `Organization`, and `PlatformAccount`.
  - `platform` (`PlatformOrganizationService.java:4–7`) imports `IdentityUserService`, `LoginRateLimiter`, `TenantUser`, `TenantUserStatus`.
- **God-Service Orchestration (`PlatformOrganizationService`):** Imports 5 domain modules (`audit`, `identity`, `notifications`, `organization`, `workflowruntime` at `PlatformOrganizationService.java:3–22`), including direct `OutboxEvent` and `OrganizationSettings` domain imports.
- **Domain Entity Leakage Across Modules:** Calling modules import JPA `@Entity` classes directly rather than DTOs/read interfaces (e.g., `dashboards` imports entities from 6 modules at `DashboardService.java:3–18`; `workflowruntime` imports 7 entities/enums from `workflowdefinition` at `WorkflowRuntimeService.java:10–17`; `attachments` imports `TenantUser`, `WorkflowInstance`, `WorkflowTask` at `AttachmentService.java:6–10`).
- **Assessment:** FlowNexus is a **partially isolated Modular Monolith** (clean `infrastructure` separation, but **acyclic module boundaries and domain-entity encapsulation are not yet enforced**).

---

## 7. Identity and Authentication Architecture

### Verified Current Implementation
- **Tenant Login (`AuthController.loginTenant`, L55–66; `AuthService.java`):** Two-step flow (`POST /api/auth/identify-organization` -> `POST /api/auth/login`). Verifies `BCryptPasswordEncoder` (`SecurityConfig.java:20–23`), `TenantUser::isActive`, and `Organization::isActive`. **Note:** `AuthService.loginTenant` (L128–134) does **not** block login when `emailVerified == false`.
- **Platform Login (`AuthController.loginPlatform`, L68–79):** Separate `PlatformAccount` / `PlatformRoleAssignment` tables (`V1:3–19`), endpoint `/api/platform/auth/login`, and `PlatformLoginPage.tsx`.
- **JWT Claims (`JwtTokenService.issue`, L68–85):** `jti`, `sub` (`actorId`), `iat`, `exp` (30m default, `application.yml:42`), `scope` (`PLATFORM`|`TENANT`), `email`, `roles`, `tv` (`tokenVersion`), plus `tenantId` & `orgId` for `TENANT`.
- **Per-Request `tokenVersion` & Revocation Check (`JwtAuthenticationFilter.doFilterInternal`, L41–72 -> `AuthService.isPrincipalActive`, L395–413):** **Verified YES** — checks `revokedTokenRepository.existsByJti` (`L396`), `Organization::isActive` (`L405`), and `user.getTokenVersion() == principal.tokenVersion()` (`L408–410`) on every request.
- **Refresh Token Lifecycle (`AuthService.refresh`, L222–284):** 32-byte `SecureRandom` token, SHA-256 `tokenHash` in `refresh_tokens` (`V9:111–123`), 7-day TTL, strict rotation (`replacedByTokenId`), and **family-wide revocation on token reuse** (`"TOKEN_REUSE_DETECTED"`, `L229–236`). Cookie refresh requires `X-FlowNexus-Client` header (`AuthController.java:173–176`).
- **Organization Activation (`PlatformOrganizationService`, L429–535):** `OrganizationActivationToken` (`V12`) consumed atomically via `consumeIfPendingAndValid(tokenHash, now)` (`L476`), creates `ROLE_TENANT_ORG_ADMIN` `TenantUser` (`emailVerified = true`), activates `Organization`.
- **Email Verification (`EmailVerificationService`, L32–244; `V13`):** Tokenized verification + 60s resend cooldown (`application.yml:44`).
- **Employee Invitations & Rejoining (`InvitationService`, L72–233; `EmployeeLifecycleService`, L44–181):**
  - `deactivate` (`L44–65`): deactivates user, bumps `tokenVersion`, revokes refresh tokens, clears `TenantUserRole`s, closes `MembershipHistory`.
  - `reactivate` (`L68–144`): requires `verifiedIdentity` matching email/`userCode`, fresh `departmentId` in tenant, `DEPT_MANAGER` own-dept check, fresh `roleCodes`, updates `primaryMembership`, creates `MembershipHistory`, replaces roles.

### Discrepancies & Missing Security Controls Identified
1. **Stale JWT Roles on Role Mutation:** `IdentityUserService.replaceUserRoles` (`L114–120`) and `RbacService.assignRoleToUser` (`L139–188`) do **not** call `bumpTokenVersion()`, leaving `principal.roles()` in active JWTs stale until expiry (up to 30 min).
2. **`InvitationService` Gaps:** `invite` (`L72–128`) does **not** validate `teamId` against `tenantId`/`departmentId`; `acceptInvitation` (`L131–178`) does **not** verify `Organization::isActive` and does **not** call `invitedUser.setPrimaryMembership(departmentId, teamId, now)` (leaving `TenantUser.primaryDepartmentId` / `primaryTeamId` `NULL` on invited users).
3. **Rate Limiter & Proxy Spoofing:** `LoginRateLimiter` (`L17–63`, 20/min identifier, 40/min IP) is in-memory single-instance only, and `AuthController.extractClientIp` (`L211–217`) / `EmailVerificationController.extractClientIp` (`L52–58`) trust `X-Forwarded-For` without trusted-proxy validation.

---

## 8. Authorization Architecture

### Evaluation of Target Design: `Tenant Boundary + Permission + Role Assignment Scope + Resource-Level Authorization`

| Level | Current Status | Evidence & Gap |
|---|---|---|
| **1. Tenant Boundary** | `SUPPORTED` (with 1 in-memory query smell) | `TenantContext.requireTenantId()` (`TenantContext.java:13–45`); repo queries filter by `tenantId`. **Smell:** `IdentityUserService.listByTenantId` (`L71–75`) uses `findAll().stream().filter(...)`. |
| **2. Permission** | `PARTIALLY_SUPPORTED` (Global Union) | `AuthService.resolvePermissions()` (`L416–449`) unions all permissions across all user roles into `SecurityContextHolder` (`JwtAuthenticationFilter.java:54–59`). |
| **3. Role Assignment Scope** | `NOT_SUPPORTED` at runtime | `TenantUserRole.departmentId` (`TenantUserRole.java:30–31`, `V9:61–66`) exists in DB **only** and is ignored during permission resolution and runtime checks. |
| **4. Resource-Level Auth** | `PARTIALLY_SUPPORTED` (Ad-hoc + 3 gaps) | Enforced ad-hoc in `RbacService`, `EmployeeLifecycleService`, `SupportAccessService`, `AttachmentService`, `WorkflowRuntimeService` via `primaryDepartmentId`. **Missing** in `WorkflowDefinitionService`, `OrganizationStructureService.renameDepartment`, and `EmployeeController` list endpoints. |

### Verified Authorization Gaps Requiring Remediation
1. **`WorkflowDefinitionController` (`L27, 89–120`) & `WorkflowDefinitionService` (`L63–118`):** Only checks `SCOPE_TENANT`; **any** tenant employee can edit, publish, or archive any workflow definition in the tenant.
2. **`OrganizationController.renameDepartment` (`L47–52`) & `OrganizationStructureService.renameDepartment` (`L53–61`):** Permits `ROLE_TENANT_DEPT_MANAGER` without verifying the manager belongs to that `departmentId`.
3. **`EmployeeController.listEmployees` (`L36–40`) & `listInvitations` (`L91–96`):** Permits `ROLE_TENANT_DEPT_MANAGER` without scoping results to the manager's department (`EmployeeLifecycleService.listByTenant:147–149`).
4. **Null Department Risk:** Because `WorkflowRuntimeService` (`L161, 230, 830`) and `InvitationService` (`L86–91`) use `TenantUser.primaryDepartmentId`, centralized `AuthorizationScopeEvaluator` must explicitly **deny** department-manager-scoped queries when `primaryDepartmentId` is `NULL` (never treating `NULL` as organization-wide access).

---

## 9. Tenant Isolation Architecture

- **Application Layer:** `TenantContext.requireTenantId()` derives `tenantId` solely from the verified JWT `AuthenticatedPrincipal` (never from client headers/query/body). Cross-tenant lookups return `404 Not Found` (`ResourceNotFoundException`).
- **Database Layer (`V1`–`V13`):**
  - `organizations` (`V1:21–28`) has `id UUID PRIMARY KEY` and `tenant_id UUID NOT NULL UNIQUE`.
  - **Critical DB Gap:** Downstream tables (`tenant_users`, `departments`, `teams`, `workflow_definitions`, `workflow_instances`, `attachments`, etc.) define **independent** single-column FKs (`tenant_id -> organizations(tenant_id)` and e.g. `department_id -> departments(id)`). PostgreSQL does **not** enforce at the DB layer that `teams.department_id` or `locations.branch_id` belongs to the same `tenant_id`.
  - **Target Requirement:** Parent tables referenced by tenant-scoped FKs must carry `UNIQUE (tenant_id, id)` and child tables must use composite FKs `FOREIGN KEY (tenant_id, parent_id) REFERENCES parent(tenant_id, id)`.

---

## 10. Organization Architecture

### Database vs. Application Reality
- **Implemented (`V1`–`V2`, `V12`):** `Organization` (`organizations`), `OrganizationSettings` (`organization_settings`), `Department` (`departments`), `Team` (`teams`), `MembershipHistory` (`membership_history`), `Invitation` (`invitations`).
- **Proposed Only (`NOT_SUPPORTED`):** `business_units`, `branches`, `locations`, `employee_categories`, `designations`, `department_relationships`.

### Flat Organization & Membership Integrity
- `TenantUser.primary_department_id` and `primary_team_id` (`V1:38–39`, `TenantUser.java:46–50`) are nullable `UUID`s without DB FKs.
- **Blocker:** `invitations.department_id`, `invitations.team_id`, `membership_history.department_id`, and `membership_history.team_id` (`V2:40–60`) are `NOT NULL`, and `EmployeeController.InviteRequest:120` has `@NotNull teamId`.
- **Target Model Requirements:**
  - Support flat organizations with nullable `department_id`/`team_id` and **zero** artificial `"General"`/`"Default"` units (`OD-1`).
  - Keep `Designation`, `Role`, and `EmployeeCategory` strictly separate.
  - Keep `department_relationships` separate from `WorkflowPhase`/`WorkflowCondition` routing.
  - Treat V1 single-primary-department/team membership (`AD-11` / `UNSUPPORTED_IN_V1` for mandatory multi-unit) as a **pending Product Owner proposal**, not an approved requirement.
  - Enforce the 5-case membership validity matrix (`NULL`/`NULL` valid; Dept/`NULL` valid; Dept/Matching Team valid; `NULL`/Team invalid; Dept/Other-Dept Team invalid) in services using persisted entities.

---

## 11. Workflow Architecture

- **Workflow Definition (`V3`):** `WorkflowDefinition` (`DRAFT`/`PUBLISHED`/`ARCHIVED`, `currentPublishedVersionId`), `WorkflowVersion` (`DRAFT`/`PUBLISHED`, `uq_wf_version_number`), `WorkflowPhase` (`START`, `FORM`, `HUMAN_TASK`, `APPROVAL`, `CONDITION`, `PARALLEL_SPLIT`, `JOIN`, `END`), `WorkflowFormField`, `WorkflowCondition`. (No separate `WorkflowStage` or `WorkflowApproval` entities exist; approvals are `WorkflowPhase` nodes with `NodeType.APPROVAL`.)
- **Workflow Runtime (`V4`–`V5`, `V7`, `V9`):** `WorkflowInstance` (`DRAFT`, `IN_PROGRESS`, `SENT_BACK`, `COMPLETED`, `REJECTED`, `CANCELLED`; `pausedDuringSuspension`, `linkedPreviousInstanceId`), `WorkflowTask` (`QUEUED`, `CLAIMED`, `COMPLETED`, `REJECTED`, `CANCELLED`, `SENT_BACK`; `branchId`, `originalClaimantId`), `WorkflowParallelBranch`, `WorkflowInstanceHistory`, `TaskReassignmentHistory`.
- **Version Pinning (Verified):** Submitted `WorkflowInstance`s **do** remain stable when a new `WorkflowVersion` is published: `WorkflowRuntimeService.submit()` (`L124–129`) pins `workflowVersionId = def.getCurrentPublishedVersionId()`, and `approveTask` (`L293`) / `resubmit` (`L425, 430`) read phases/fields from `instance.getWorkflowVersionId()`. (Only unsubmitted `DRAFT` instances pick up the latest published version at submit time.)
- **SLA Gap (`V6`):** `WorkflowRuntimeService.enterPhase` (`L639–640`) starts task SLAs on sequential `HUMAN_TASK`/`APPROVAL` nodes, **but `PARALLEL_SPLIT` (`L686–688`) creates tasks without calling `slaService.startTaskSla`**. Furthermore, `SlaService.evaluateSlaAt` (`L76–95`) is **never** scheduled automatically—it runs only when `POST /api/sla/evaluate` (`SlaController.java:49–56`) is called manually.

---

## 12. Discovery and AI Architecture

- **Repository Reality:** **0** Discovery entities, tables, APIs, questionnaire models, blueprint models, configuration versions, or AI provider dependencies exist (`apps/api/pom.xml`, `apps/api/src/main/java`).
- **Reusable Components:** `PlatformOrganizationService` activation flow (`V12`), `RbacService` permission catalog (`permissions` table, `V9`), `OrganizationStructureService` (`departments`/`teams`), `AuditService` (`V1`), `GlobalExceptionHandler` (`409 Conflict` for gate).
- **Build-From-Scratch Components:** `organizationdiscovery` module, `discovery_sessions`, `discovery_answers`, `discovery_documents`, `blueprint_analysis_jobs`, `architecture_blueprints`, `configuration_versions`, `LEGACY_GRANDFATHERED` backfill (`OD-5`), `BlueprintAnalyzer` + `RULE_BASED_FALLBACK` (`OD-3`), fail-closed schema/allowlist validator, and `InvitationService` `CORE == APPROVED` gate (`M5`).

---

## 13. Document Ingestion Architecture

- **Current (`AttachmentService.java:27–143`, `V6:68–81`):**
  - `attachments` requires `instance_id NOT NULL` (`V6:72`).
  - Validates `MAX_BYTES = 10 MB` (`L29`) and `ALLOWED_TYPES` (`pdf`, `png`, `jpeg`, `txt`, `L30–31`) via `Content-Type` header only.
  - **Metadata-only:** `storageKey` is an opaque string (`L65`); `GET /api/attachments/{id}/download` (`AttachmentController.java:54–69`) returns JSON, not file bytes.
  - `issueSignedDownloadUrl` / `verifyAndGetForDownload` (`L79–110`) uses `HmacSHA256` with `flownexus.security.jwt-secret` (300s TTL).
  - `ScanStatus` (`PENDING`, `CLEAN`, `INFECTED`) is toggled manually via `POST /api/attachments/{id}/scan` (`L37–44`).
- **Missing Controls for Target `Upload → Quarantine → Scan → CLEAN → Extraction → Analysis`:**
  1. Real binary storage (`DocumentStorageAdapter` / S3-compatible object storage with immutable object/version IDs).
  2. Magic-byte file signature validation + SHA-256 content hash.
  3. Malware scanner integration + explicit state machine (`QUARANTINED`, `SCAN_RETRY_PENDING`, `SCAN_FAILED`, `REJECTED`, `CLEAN`) with bounded retries and fail-closed scanner-failure handling.
  4. Safe in-memory text extraction (page/char/zip-bomb limits) gated strictly on `scanStatus == CLEAN`.
  5. Retention & purge policy for quarantined/rejected/expired artifacts.

---

## 14. Async Processing and Integration Architecture

| Category | Verified Status | Evidence |
|---|---|---|
| **Spring/Java Async (`@Async`, `@Scheduled`, `TaskExecutor`, `ExecutorService`, `CompletableFuture`)** | **Not identified in inspected code** | 0 occurrences across `apps/api/src/main/java/**/*.java`. |
| **Transactional Outbox (`OutboxEvent`, `V6:36–47`)** | **Partially implemented** | `NotificationService.recordOutboxEvent` (`L32–35`) writes `PENDING` rows transactionally; `dispatchPendingOutbox` (`L77–84`) only marks rows `PUBLISHED` via manual `POST /api/outbox/dispatch` (`NotificationController.java:46–52`)—no poller or broker. |
| **Email Integration (`JavaMailSender`, Brevo SMTP)** | **Confirmed** | `EmailService.java:22`, `MailProperties.java:6`, `application.yml:15–29`, profile-switched `Smtp*` (`!dev & !test`) vs `Logging*` (`dev,test`) senders. |
| **AI / External HTTP Clients** | **Not identified in inspected code** | 0 occurrences of `RestTemplate`, `WebClient`, `RestClient`, `HttpClient`, or LLM SDKs. |
| **Durable Job Tables / Retry / Idempotency** | **Workflow-only idempotency** | `workflow_instances` has `uq_wf_inst_idemp` (`V4:33`); no generic durable job queue or retry/lease-recovery table exists. |

---

## 15. Data Architecture

- **Tenant Root (`V1:21–28`):** `organizations` has `id UUID PRIMARY KEY` and `tenant_id UUID NOT NULL UNIQUE`. Both keys are referenced by downstream tables.
- **Flyway Locations (`application.yml:14`):** `classpath:db/migration` (`V1`–`V10`, `V12`–`V13`) and `classpath:db/postgresql` (`V11` using PostgreSQL 15+ `NULLS NOT DISTINCT` at `V11:2–6`).
- **Compatibility Baseline:** PostgreSQL 16 (`infra/docker-compose.yml:3`). H2 test profile cannot validate `V11` or PostgreSQL-specific constraints (`PostgresV12MigrationVerificationTest` is environment-gated).
- **Critical Data Gaps:**
  1. Independent single-column FKs do not enforce same-tenant parent integrity (requires parent `UNIQUE (tenant_id, id)` + composite FKs, e.g., for `locations.branch_id` and `locations.organization_id`).
  2. `invitations` and `membership_history` `NOT NULL` on `department_id`/`team_id` (`V2:40–60`) conflict with flat organizations (`OD-1`).
  3. Domain-specific uniqueness (not blanket `(tenant_id, code)`) is required for non-coded tables (`discovery_sessions`, `discovery_answers`, `discovery_documents`, `blueprint_analysis_jobs`, `architecture_blueprints`, `configuration_versions`, `department_relationships`).

---

## 16. Audit and Observability

- **Audit (`V1:68–86`, `AuditEvent.java:18`, `AuditService.java:16–95`):** Append-only (`updatable = false`), captures `scope`, `tenantId`, `organizationId`, `actorId`, `actorRole`, `entityType`, `entityId`, `action`, `correlationId` (from `MDC`), `source`, `reason`, `metadataJson`, `occurredAt`.
- **Exception Handling (`GlobalExceptionHandler.java:17–64`):** Standardized JSON error envelope with `correlationId` from `MDC` (`CorrelationIdFilter`).
- **Health & Metrics:** `spring-boot-starter-actuator` and Micrometer are **absent** from `apps/api/pom.xml:25–99`. Only custom `HealthController` (`HealthController.java:11–24`) exists (`GET /actuator/health` -> `SELECT 1`). **No** `/actuator/metrics`, `/actuator/prometheus`, or distributed tracing (OpenTelemetry) exist.

---

## 17. Infrastructure and Deployment

- **Docker (`infra/docker-compose.yml:1–20`):** Defines **only** `postgres:16-alpine` (`flownexus-postgres`, port `5432`, healthcheck `pg_isready`).
- **Missing Infrastructure for Target HLD:** No `Dockerfile`/compose services for `apps/api` or `apps/web`, no worker container/profile, no S3/MinIO object storage, no ClamAV/malware scanner service, no Redis (for distributed `LoginRateLimiter`), and no secrets manager integration beyond env-var substitution in `application.yml`.
- **Single-Instance Bottleneck:** `LoginRateLimiter` (`L22`) uses local `ConcurrentHashMap`; scaling `apps/api` horizontally requires Redis/shared store or edge rate limiting.

---

## 18. Architecture Decision Validation (`HLD-01` – `HLD-10`)

> All decisions below remain **`PROPOSED — PENDING PRODUCT OWNER APPROVAL`**.

| ID | Proposed Decision | Current Evidence | Compatibility | Benefits | Risks | Required Changes | Dependencies | Recommendation | PO Approval Required |
|---|---|---|---|---|---|---|---|---|---|
| **HLD-01** | Shared PostgreSQL DB & schema with tenant-scoped rows | `V1`–`V13` use `tenant_id` on all tenant tables; `TenantContext` enforces JWT `tenantId`. | High | Low operational overhead; transactional joins; matches `V1`–`V13`. | Cross-tenant FK bypass via independent FKs; noisy neighbor at scale. | Add `UNIQUE (tenant_id, id)` on parent tables + composite FKs; fix `IdentityUserService.listByTenantId`. | PostgreSQL 16, Flyway | **KEEP (with composite FK hardening)** | **Yes** |
| **HLD-02** | Modular Monolith | 11 modules under `com.flownexus.modules`; `ModuleBoundaryTest` (`ArchUnit`). | High | Atomic transactions across `organization`, `identity`, `audit`, `discovery`. | Cyclic `platform`↔`identity` coupling & 74 cross-module entity imports. | Break `platform`↔`identity` cycle; introduce module facades/DTOs; add ArchUnit cycle rules. | `ModuleBoundaryTest`, `sharedkernel` | **KEEP (with ArchUnit cycle rules)** | **Yes** |
| **HLD-03** | V1 single primary dept/team membership | `TenantUser.primary_department_id`/`primary_team_id` (`V1:38–39`, nullable, no FKs). | Medium | Keeps Phase 4–7 queue/visibility stable; clean flat-org path. | `V2` `NOT NULL` on `invitations`/`membership_history`; `InvitationService` skips `setPrimaryMembership`. | Nullable `V2` FKs; 5-case membership validation; `AD-11` `UNSUPPORTED_IN_V1` gate + PO exception governance. | `organization`, `identity`, `workflowruntime` | **MODIFY (add integrity matrix & PO exception governance)** | **Yes** |
| **HLD-04** | Hybrid RBAC with scoped resource authorization | `TenantUserRole.departmentId` (`V9`) unused; `AuthService.resolvePermissions` unions globally; 3 auth gaps found. | Low-Medium (needs refactor) | Eliminates cross-dept privilege leakage & controller-only auth gaps. | Refactoring all service entry points; stale JWT roles until expiry. | Build `AuthorizationScopeEvaluator`; fix 3 auth gaps; bump `tokenVersion` on role assignment. | `identity`, `sharedkernel`, `workflowruntime`, `organization` | **MODIFY (implement `AuthorizationScopeEvaluator` in M0 before Discovery)** | **Yes** |
| **HLD-05** | DB-backed durable asynchronous jobs | 0 `@Async`/`@Scheduled`/`TaskExecutor`; `OutboxEvent` (`V6`) is manual-dispatch only. | High | Zero new broker ops; restart-recoverable; transactional with Discovery state. | DB polling load at high scale; requires lease/heartbeat recovery. | Create `blueprint_analysis_jobs` + bounded poller, lease timeout, retries, idempotency; wire `OutboxEvent` & `SlaService` pollers. | PostgreSQL 16, `notifications`, `sla`, `organizationdiscovery` | **KEEP (with lease recovery & bounded retries)** | **Yes** |
| **HLD-06** | Object storage with secure quarantine & scanning | `AttachmentService` (`V6`) is metadata-only (`instance_id NOT NULL`), manual scan toggle, no blob store. | Low (build new) | Isolates untrusted policy docs; prevents malware/zip-bomb/SSRF leaks. | Scanner outage blocking UX if fail-open or poorly communicated. | Add `DocumentStorageAdapter`, `discovery_documents`, magic-byte/hash checks, 5-state scanner machine (`QUARANTINED`..`CLEAN`), safe extraction. | S3/MinIO, AV scanner, `sharedkernel`, `audit` | **MODIFY (explicitly separate `SCAN_FAILED` vs `REJECTED`)** | **Yes** |
| **HLD-07** | Provider-agnostic AI adapter | 0 AI SDKs/HTTP clients in `pom.xml` or `apps/api`. | High (greenfield) | Vendor independence; offline `RULE_BASED_FALLBACK` testability. | Prompt injection; hallucinated/privileged permissions. | Define `BlueprintAnalyzer` SPI, untrusted-input isolation, strict JSON schema + fail-closed `permissions` allowlist validation. | `HLD-05`, `identity` (`PermissionRepository`) | **KEEP (with fail-closed permission validation)** | **Yes** |
| **HLD-08** | Separate Workflow Definition & Workflow Runtime | `WorkflowDefinition`/`Version` (`V3`) vs `WorkflowInstance`/`Task` (`V4`–`V5`); `submit` pins `workflowVersionId`. | High | Already implemented; in-flight instances survive new version publication. | `PARALLEL_SPLIT` skips `slaService.startTaskSla`; no auth check in `WorkflowDefinitionService`. | Add `WorkflowDefinitionService` RBAC/scope checks; start SLAs on `PARALLEL_SPLIT` tasks; schedule `SlaService`. | `workflowdefinition`, `workflowruntime`, `sla` | **KEEP (fix auth & parallel SLA gaps)** | **Yes** |
| **HLD-09** | Human approval before configuration publication | No Discovery/Approval lifecycle exists; `RbacService` allows custom roles without diff/revocation. | High (greenfield) | Prevents silent AI privilege escalation; clear audit trail (`OD-2`). | Onboarding deadlock if 2nd admin required (solved by single Org Admin `OD-2`). | Build Core/Operational lifecycle, provenance separation (`Origin`/`Analysis`/`Review`/`Status`), `vN+1` role-permission diff + `tokenVersion` bump. | `organizationdiscovery`, `identity`, `audit` | **KEEP** | **Yes** |
| **HLD-10** | Containerized app & independently deployable worker capability | `infra/docker-compose.yml` has Postgres 16 only; `LoginRateLimiter` is in-memory; no Actuator metrics. | Medium | Enables independent scaling of AI/scan/SLA/outbox workers without blocking HTTP. | Distributed rate-limiter inconsistency (`LoginRateLimiter`); missing health/metrics probes. | Add app/worker Dockerfiles & profiles; externalize `LoginRateLimiter` (Redis) if multi-instance; add Actuator/Micrometer metrics. | `HLD-05`, Docker, Redis (if scaled) | **MODIFY (add metrics & externalized rate limiter for multi-instance)** | **Yes** |

---

## 19. Current vs. Target Gap Analysis

### Matrix A — Current vs. Target
| Architecture Area | Current Implementation | Evidence | Target Design | Gap | Risk | Recommendation |
|---|---|---|---|---|---|---|
| **Auth & Session** | JWT (`30m`) + rotating SHA-256 refresh tokens + `tokenVersion` check per request. | `JwtTokenService`, `AuthService:222–284, 395–413` | Same + `tokenVersion` bump on role changes + trusted proxy IP handling. | Role mutations don't bump `tokenVersion`; `X-Forwarded-For` trusted blindly. | High | Fix in **M0** before Discovery. |
| **Authorization (RBAC)** | Global permission union in `SecurityContext`; ad-hoc `primaryDepartmentId` checks. | `AuthService:416–449`, `JwtAuthenticationFilter:54–59` | `Tenant + Permission + Role Scope + Resource` via `AuthorizationScopeEvaluator`. | `TenantUserRole.departmentId` unused; 3 controller/service auth gaps. | Critical | Build `AuthorizationScopeEvaluator` in **M0**. |
| **Tenant DB Isolation** | Single-column FKs to `organizations(tenant_id)` & parent `id`. | `V1`–`V13` | Composite `(tenant_id, id)` parent keys & composite FKs. | Cross-tenant parent references not blocked by PostgreSQL. | High | Enforce composite FKs in **M1**+. |
| **Org Structure** | `organizations`, `departments`, `teams`, `membership_history`, `invitations` (`NOT NULL`). | `V1`, `V2`, `V12` | Flat orgs (nullable FKs) + `business_units`, `branches`, `locations`, `designations`, `categories`, `department_relationships`. | `V2` `NOT NULL` blocks flat orgs; 6 new entities missing; `InvitationService` skips `setPrimaryMembership`. | High | Deliver in **M1**. |
| **Workflow & SLA** | Version-pinned runtime (`workflowVersionId`); manual SLA evaluation. | `WorkflowRuntimeService:124–129`, `SlaController:49–56` | Same + `WorkflowDefinitionService` auth + `PARALLEL_SPLIT` SLA + scheduled SLA evaluation. | Missing definition auth; missing parallel SLA; no scheduler. | Medium | Fix in **M0/M1** + **M4** scheduler. |
| **Discovery & AI** | Not implemented. | 0 classes/deps in `apps/api` | Guided Wizard, Core/Operational lifecycle, durable `BlueprintAnalyzer`, fail-closed allowlist, `CORE == APPROVED` invite gate. | Entire module missing. | High | Deliver in **M2**, **M4**, **M5**. |
| **Document Ingestion** | Metadata-only `attachments` (`instance_id NOT NULL`), manual scan status. | `AttachmentService:27–143`, `V6:68–81` | `discovery_documents`, `DocumentStorageAdapter`, magic-byte/hash, 5-state scanner machine, safe extraction. | No blob store, no scanner, no parser, no signature/hash check. | Critical | Deliver in **M3**. |
| **Async & Observability** | Synchronous request threads; manual `OutboxEvent`; custom `/actuator/health`. | `NotificationController:46–52`, `HealthController:11–24` | DB-backed durable job poller, scheduled outbox/SLA, Actuator/Micrometer metrics. | No async/scheduler infrastructure or metrics. | High | Deliver poller/metrics in **M3/M4**. |

### Matrix B — Module Readiness
| Module | Current State | Dependencies | Architectural Coupling | Missing Capabilities | LLD Readiness |
|---|---|---|---|---|---|
| `sharedkernel` | Implemented (`TenantContext`, `CorrelationIdFilter`, `EmailService`, `GlobalExceptionHandler`) | None | Clean | `AuthorizationScopeEvaluator` SPI, storage/scanner ports | **Ready (for M0)** |
| `identity` | Implemented (JWT, refresh rotation, RBAC, email verification) | `audit`, `platform` | **Cyclic** with `platform` | Scope-bound role resolution, `tokenVersion` bump on role change | **Ready (for M0)** |
| `audit` | Implemented (append-only `AuditEvent`) | None | Clean | Discovery/scanner/exception audit event types | **Ready** |
| `organization` | Implemented (`Department`, `Team`, `Invitation`, `MembershipHistory`) | `audit`, `identity` | Moderate (imports `TenantUser`) | Nullable flat-org FKs, `teamId` validation, `setPrimaryMembership`, 6 new entities | **Ready (for M1)** |
| `workflowdefinition` | Implemented (versioned drafts & publish) | None | Clean | Role/scope authorization checks on mutations | **Ready (for M0 fix)** |
| `workflowruntime` | Implemented (version-pinned instances, tasks, parallel branches) | `audit`, `identity`, `notifications`, `sla`, `workflowdefinition` | High (imports 7 `workflowdefinition` entities) | Flat-org queue routing, `PARALLEL_SPLIT` SLA start, `AuthorizationScopeEvaluator` | **Ready (after M0/M1)** |
| `sla` | Partial (manual evaluation) | `notifications` | Low | Background scheduler, automatic escalation | **Ready (after M4 poller)** |
| `notifications` | Partial (manual outbox dispatch) | None | Clean | Background outbox poller & retry worker | **Ready (after M4 poller)** |
| `platform` | Implemented (`Organization`, activation, `SupportAccess`) | `audit`, `identity`, `notifications`, `organization`, `workflowruntime` | **High / Cyclic** (`5` modules) | Decouple `PlatformOrganizationService`; `LEGACY_GRANDFATHERED` backfill | **Needs Decoupling** |
| `attachments` | Stubbed (metadata-only) | `identity`, `workflowruntime` | Moderate | Blob storage, AV scanner, magic-byte/hash | **Blocked (by HLD-06)** |
| `dashboards` | Implemented (read aggregations) | 6 modules | **High** (reads 6 modules' entities) | Read-model DTOs/queries; Discovery dashboard widgets | **Needs Read-Model Cleanup** |
| `organizationdiscovery` *(New)* | **Not Implemented** | `organization`, `identity`, `audit`, `sharedkernel` | N/A | Entire module + AI + Document ingestion | **Blocked (by PO HLD/AD approval)** |

### Matrix C — Security Gaps
| Security Control | Existing Enforcement | Evidence | Risk | Required Target Behavior | Test Requirement |
|---|---|---|---|---|---|
| **Scoped Role Authorization** | Global permission union; `TenantUserRole.departmentId` ignored | `AuthService:416–449`, `TenantUserRole:30` | **Critical** | `AuthorizationScopeEvaluator` binds `(permission, roleScope, targetResource)` | Cross-department role denial (`403`) |
| **Workflow Definition Auth** | `SCOPE_TENANT` only | `WorkflowDefinitionController:27`, `WorkflowDefinitionService:63–118` | **Critical** | Require `ORG_ADMIN` / `DEPT_MANAGER` (own dept) / `WORKFLOW_MANAGE` | Unauthorized employee edit/publish -> `403` |
| **Dept Manager Scoping** | Missing on `renameDepartment`, `listEmployees`, `listInvitations` | `OrganizationStructureService:53–61`, `EmployeeController:36–40, 91–96` | **High** | Enforce manager's `primaryDepartmentId`; deny if `NULL` | `NULL`-dept manager & cross-dept rename/list -> `403` |
| **Role Mutation Revocation** | `tokenVersion` not bumped on `assignRoleToUser`/`replaceUserRoles` | `RbacService:139–188`, `IdentityUserService:114–120` | **High** | Bump `tokenVersion` + revoke refresh tokens immediately (`OD-6`) | Old JWT rejected (`401`) immediately after role change |
| **Invitation Integrity** | `teamId` not validated; `acceptInvitation` skips `Organization::isActive` & `setPrimaryMembership` | `InvitationService:72–178` | **High** | Validate 5-case dept/team matrix & active org; persist primary membership | Invalid dept/team combo & suspended-org accept rejected |
| **Cross-Tenant DB FKs** | Independent single-column FKs | `V1`–`V13` | **High** | Composite `FOREIGN KEY (tenant_id, parent_id)` | Real PostgreSQL cross-tenant FK insert rejected |
| **Rate Limiter & Proxy IP** | In-memory map; trusts `X-Forwarded-For` blindly | `LoginRateLimiter:22`, `AuthController:211–217` | **Medium** | Trusted-proxy validation + Redis/shared store for multi-instance | Spoofed `X-Forwarded-For` ignored |
| **Document Scan Fail-Closed** | Manual `ScanStatus`; no real scanner | `AttachmentService:112–143` | **Critical** | Scanner outage/timeout/error/invalid verdict -> `SCAN_FAILED`, never `CLEAN` | Scanner failure/timeout/retry exhaustion blocks extraction |
| **AI Permission Allowlist** | Not implemented | N/A | **Critical** | Unknown/platform/reserved permissions fail proposal validation closed | Prompt-injected `ROLE_PLATFORM_SUPER_ADMIN` fails validation |

### Matrix D — HLD Decisions
| HLD Decision ID | Current Evidence | Recommendation | Dependencies | Open Questions | Approval Status |
|---|---|---|---|---|---|
| `HLD-01` | Shared DB/schema (`V1`–`V13`); independent FKs | **KEEP (harden composite FKs)** | PostgreSQL 16 | None | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-02` | 11 modules + `ModuleBoundaryTest` (`ArchUnit`) | **KEEP (add cycle rules)** | `ArchUnit` | None | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-03` | `TenantUser` single nullable dept/team (`V1:38–39`); `V2` `NOT NULL` | **MODIFY (integrity matrix + PO exception)** | `OD-1`, `OD-4`, `AD-11` | Confirm `AD-11` PO exception expiry policy | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-04` | Global permission union; 3 auth gaps | **MODIFY (M0 `AuthorizationScopeEvaluator` first)** | `OD-6`, `AD-01`, `AD-10` | None | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-05` | 0 async workers; manual `OutboxEvent` | **KEEP (DB job table + poller)** | `OD-3`, `AD-07` | Worker polling interval & lease TTL | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-06` | Metadata-only `AttachmentService` (`V6`) | **MODIFY (5-state scanner + object store)** | `AD-06`, S3/MinIO, AV | Select object store (S3/MinIO) & AV engine (ClamAV) | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-07` | 0 AI clients | **KEEP (fail-closed allowlist)** | `OD-3`, `HLD-05` | Select primary LLM provider | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-08` | Version-pinned runtime (`V3`–`V5`); parallel SLA gap | **KEEP (fix auth & parallel SLA)** | `workflowdefinition`, `sla` | None | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-09` | No Discovery lifecycle | **KEEP** | `OD-2`, `OD-5`, `AD-08`, `AD-09` | Confirm `LEGACY_GRANDFATHERED` criteria | `PROPOSED — PENDING PO APPROVAL` |
| `HLD-10` | Postgres-only `docker-compose.yml`; no metrics | **MODIFY (add worker/metrics/Redis)** | `HLD-05`, `HLD-06` | Confirm deployment topology (single vs multi-container) | `PROPOSED — PENDING PO APPROVAL` |

### Matrix E — LLD Readiness
- **Ready for LLD (after PO sign-off on `HLD-01`–`HLD-04`, `HLD-08`):** `sharedkernel` (`AuthorizationScopeEvaluator`), `identity` (scoped resolution + `tokenVersion` on role mutations), `workflowdefinition` (mutation auth), `organization` (flat-org nullable FKs + 5-case membership validation + new org entities), `audit`.
- **Blocked from LLD Pending PO / Infra Decisions:** `organizationdiscovery` (awaits `OD-1`–`OD-6` & `HLD-05`/`07`/`09` approval), `attachments` / Document Ingestion (awaits `HLD-06` object-storage & AV-engine selection), `platform` & `dashboards` (require decoupling/read-model refactor plan), `sla` & `notifications` background dispatch (await `HLD-05`/`HLD-10` worker topology).

---

## 20. Security and Reliability Risks

1. **Privilege Escalation via Unprotected Workflow Definition Endpoints (`Critical`):** Any authenticated tenant user can alter or publish workflow definitions (`WorkflowDefinitionController:27`).
2. **Cross-Department Data/Action Exposure (`Critical`):** `TenantUserRole.departmentId` is ignored and `DEPT_MANAGER` list/rename endpoints lack department filtering.
3. **Cross-Tenant Reference Corruption (`High`):** Single-column FKs allow cross-tenant `branch_id`/`department_id` links if a service check is missed.
4. **Silent Failure of Async Notifications & SLAs (`High`):** `OutboxEvent` and `SlaService` never run unless manually triggered via REST endpoints.
5. **Single-Instance Rate Limiter & Unvalidated `X-Forwarded-For` (`Medium`):** Enables rate-limit bypass via header spoofing or horizontal scaling.

---

## 21. Architecture Diagrams

### 1. Current System Architecture (`CURRENT`)
```mermaid
flowchart LR
  SPA["React 18 SPA (apps/web)"] -->|HTTPS JSON + Bearer JWT / fn_refresh Cookie| API["Spring Boot 3.3.5 Monolith (apps/api)"]
  API -->|JDBC / Flyway V1-V13| PG["PostgreSQL 16 (docker-compose)"]
  API -->|JavaMailSender SMTP| SMTP["Brevo SMTP Relay"]
  API -.->|Manual REST Only| OUTBOX["Outbox / SLA (No Background Worker)"]
```

### 2. Proposed Target System Architecture (`PROPOSED TARGET`)
```mermaid
flowchart LR
  SPA["React 18 SPA"] -->|HTTPS + Proxy-Validated IP| API["FlowNexus API Monolith"]
  API --> AUTHZ["AuthorizationScopeEvaluator"]
  API --> PG["PostgreSQL 16 (Composite Tenant FKs + Jobs)"]
  API -->|Upload Quarantine| OBJ["Object Storage (S3/MinIO)"]
  WRK["Background Worker (Poller / Separate Container)"] -->|Poll Jobs/Outbox/SLA| PG
  WRK -->|Scan| AV["Malware Scanner"]
  WRK -->|Untrusted Text| AI["BlueprintAnalyzer (LLM + Fallback)"]
  WRK -->|Emails| SMTP["SMTP Provider"]
```

### 3. Backend Module Dependency Diagram (`CURRENT` vs `PROPOSED TARGET` Boundary)
```mermaid
flowchart TD
  SK["sharedkernel"]
  AUD["audit"]
  NOTIF["notifications"]
  WFDEF["workflowdefinition"]
  ID["identity"]
  ORG["organization"]
  SLA["sla"]
  WFRUN["workflowruntime"]
  ATT["attachments"]
  PLAT["platform"]
  BILL["billing"]
  DASH["dashboards"]
  DISC["organizationdiscovery (PROPOSED TARGET)"]

  ID -->|CURRENT cycle| PLAT
  PLAT -->|CURRENT cycle| ID
  PLAT --> ORG
  PLAT --> WFRUN
  PLAT --> NOTIF
  PLAT --> AUD
  ORG --> ID
  ORG --> AUD
  WFRUN --> WFDEF
  WFRUN --> ID
  WFRUN --> SLA
  WFRUN --> NOTIF
  WFRUN --> AUD
  SLA --> NOTIF
  ATT --> WFRUN
  ATT --> ID
  BILL --> PLAT
  BILL --> AUD
  DASH --> ID
  DASH --> ORG
  DASH --> PLAT
  DASH --> SLA
  DASH --> WFRUN
  DASH --> NOTIF
  DISC -.->|PROPOSED| ORG
  DISC -.->|PROPOSED| ID
  DISC -.->|PROPOSED| AUD
  DISC -.->|PROPOSED| SK
```

### 4. Tenant Isolation Architecture (`CURRENT` vs `PROPOSED TARGET`)
```mermaid
flowchart TD
  REQ["HTTP Request + Bearer JWT"] --> FILT["JwtAuthenticationFilter (CURRENT)"]
  FILT --> CTX["TenantContext.requireTenantId() (CURRENT)"]
  CTX --> SVC["Service Layer"]
  SVC -->|CURRENT: Single-Column FKs| DB1["PostgreSQL: tenant_id -> organizations(tenant_id) + parent_id -> parent(id)"]
  SVC -->|PROPOSED TARGET: Composite FKs| DB2["PostgreSQL: FOREIGN KEY (tenant_id, parent_id) REFERENCES parent(tenant_id, id)"]
```

### 5. Authentication Sequence (`CURRENT` — Tenant, Platform, Org Activation, Employee Invite)
```mermaid
sequenceDiagram
  autonumber
  participant U as User / Browser
  participant API as AuthController & AuthService (CURRENT)
  participant DB as PostgreSQL (V1, V9, V12, V13)

  Note over U,DB: 1. Tenant Login (CURRENT)
  U->>API: POST /api/auth/identify-organization (orgCode)
  API-->>U: organizationSummary
  U->>API: POST /api/auth/login (orgCode, email, password)
  API->>DB: Verify TenantUser.isActive, BCrypt, Organization.isActive
  API->>DB: Store SHA-256 RefreshToken (familyId)
  API-->>U: Access JWT (tv, roles, tenantId) + fn_refresh HttpOnly Cookie

  Note over U,DB: 2. Platform Admin Login (CURRENT)
  U->>API: POST /api/platform/auth/login (email, password)
  API->>DB: Verify PlatformAccount & PlatformRoleAssignment
  API-->>U: Access JWT (scope=PLATFORM, tv) + fn_refresh Cookie

  Note over U,DB: 3. Organization Activation (CURRENT)
  U->>API: POST /api/auth/activate-organization (token, password)
  API->>DB: consumeIfPendingAndValid(tokenHash) -> Create ORG_ADMIN -> Activate Org
  API-->>U: Activation Complete

  Note over U,DB: 4. Employee Invitation & Activation (CURRENT)
  U->>API: POST /api/invitations/accept (token, password)
  API->>DB: Create ACTIVE TenantUser + TenantUserRole + MembershipHistory
  Note right of DB: GAP: skips Org.isActive & setPrimaryMembership
```

### 6. Authorization Decision Flow (`CURRENT` vs `PROPOSED TARGET`)
```mermaid
flowchart TD
  R["Request (JWT)"] --> P1["SecurityConfig + @PreAuthorize (CURRENT)"]
  P1 -->|CURRENT: Global Union| P2["Ad-hoc Service Check (primaryDepartmentId)"]
  P2 -->|GAP: Skipped in WorkflowDef & Dept Rename/List| ALLOW1["Allow / 403"]

  R2["Request (JWT)"] --> T1["Verify target.tenantId == principal.tenantId (PROPOSED TARGET)"]
  T1 -->|Mismatch| N404["404 Not Found"]
  T1 -->|Match| T2["Load TenantUserRoles + Persisted Membership (PROPOSED TARGET)"]
  T2 --> T3{"Active Role Grants Permission AND Bound Scope Covers Target?"}
  T3 -->|Yes| ALLOW2["Allow"]
  T3 -->|No / Missing Scope / NULL Dept Manager| D403["403 Forbidden (Deny-by-Default)"]
```

### 7. Organization Configuration Structure (`CURRENT` vs `PROPOSED TARGET`)
```mermaid
flowchart TD
  ORG["Organization (CURRENT V1/V12)"] --> DEPT["Department (CURRENT V2)"]
  ORG --> BU["BusinessUnit (PROPOSED M1)"]
  ORG --> BR["Branch (PROPOSED M1)"]
  ORG --> LOC["Location (PROPOSED M1: composite FK tenant_id+org_id, optional tenant_id+branch_id)"]
  ORG --> EC["EmployeeCategory (PROPOSED M1)"]
  ORG --> DES["Designation (PROPOSED M1)"]
  DEPT --> TEAM["Team (CURRENT V2)"]
  DEPT -.->|PROPOSED M1| DREL["DepartmentRelationship (Cycle Checked)"]
  USER["TenantUser (CURRENT V1)"] -.->|Nullable Single Primary V1| DEPT
  USER -.->|Nullable Single Primary V1| TEAM
```

### 8. Workflow Definition and Runtime (`CURRENT` vs `PROPOSED TARGET`)
```mermaid
flowchart LR
  subgraph DEF["Workflow Definition (CURRENT V3)"]
    WD["WorkflowDefinition (DRAFT/PUBLISHED/ARCHIVED)"] --> WV["WorkflowVersion (v1 PUBLISHED, v2 DRAFT)"]
    WV --> WP["WorkflowPhase + FormField + Condition"]
  end
  subgraph RUN["Workflow Runtime (CURRENT V4-V5)"]
    WI["WorkflowInstance (Pins workflowVersionId on submit)"] --> WT["WorkflowTask (QUEUED/CLAIMED/COMPLETED)"]
    WI --> WB["WorkflowParallelBranch"]
  end
  WV -->|Pinned at submit| WI
  WT -.->|PROPOSED: Fix PARALLEL_SPLIT + Scheduled Eval| SLA["SlaTracker / SlaService"]
```

### 9. Organization Discovery and AI Blueprint Lifecycle (`PROPOSED TARGET`)
```mermaid
flowchart LR
  NS["NOT_STARTED (Pending Org)"] --> IP["IN_PROGRESS (Wizard + Docs)"]
  IP -->|Submit Job| JOB["BlueprintAnalysisJob (PENDING -> PROCESSING -> COMPLETED/FAILED)"]
  JOB -->|Schema + Fail-Closed Allowlist| PR["PENDING_REVIEW (AI_INFERRED / RULE_BASED_FALLBACK)"]
  PR -->|Clarifications / Conflicts| CR["CHANGES_REQUESTED"]
  CR --> PR
  PR -->|Org Admin Approval + AD-11 Gate| APP["APPROVED (Core Materialized -> Invites Unblocked)"]
  LEG["Active Legacy Org"] -.->|Backfill OD-5| LGF["LEGACY_GRANDFATHERED"]
```

### 10. Secure Document Ingestion Lifecycle (`PROPOSED TARGET`)
```mermaid
flowchart LR
  UP["Upload (Admin)"] -->|Magic-Byte & Size Fail| REJ["REJECTED (Blocked & Audited)"]
  UP -->|Valid Signature| Q["QUARANTINED"]
  Q --> SC["SCANNING"]
  SC -->|Trusted Clean Verdict| CL["CLEAN"]
  SC -->|Malware / Policy Violation| REJ
  SC -->|Transient Error within Bound| SRP["SCAN_RETRY_PENDING"]
  SRP -->|Retry| SC
  SC -->|Terminal Error / Invalid Verdict| SF["SCAN_FAILED (Quarantined, Extraction Blocked)"]
  SRP -->|Retry Exhausted| SF
  CL -->|In-Memory Limits| EXT["Safe Text Extraction -> AI Analysis"]
```

### 11. Asynchronous Job Processing (`PROPOSED TARGET`)
```mermaid
flowchart TD
  API["API Request (POST /analyze)"] -->|Idempotent Insert| DB["blueprint_analysis_jobs (PENDING)"]
  POL["Bounded Poller / Worker"] -->|Claim with Lease & Heartbeat| DB
  DB -->|PROCESSING| RUN["Document Fetch + BlueprintAnalyzer"]
  RUN -->|Valid JSON + Allowlist Pass| OK["COMPLETED (Save Blueprint)"]
  RUN -->|Validation / Provider Error| ERR["Retry if Bounded else FAILED / RULE_BASED_FALLBACK"]
  POL -->|Crash Recovery| REC["Reclaim Expired Lease Jobs"]
```

### 12. Deployment Architecture (`CURRENT` vs `PROPOSED TARGET`)
```mermaid
flowchart TD
  subgraph CUR["CURRENT (infra/docker-compose.yml)"]
    PG1["postgres:16-alpine"]
  end
  subgraph TGT["PROPOSED TARGET"]
    LB["Reverse Proxy (Trusted X-Forwarded-For)"] --> API2["flownexus-api Container(s) + Actuator"]
    API2 --> RD["Redis (Rate Limiter, if Multi-Instance)"]
    API2 --> PG2["PostgreSQL 16"]
    API2 --> S3["Object Storage (S3/MinIO)"]
    WRK2["flownexus-worker Container"] --> PG2
    WRK2 --> S3
    WRK2 --> AV2["ClamAV / Scanner"]
    WRK2 --> LLM["External LLM API"]
  end
```

---

## 22. LLD Readiness Assessment

- **Ready for LLD (post-PO approval of `HLD-01`–`HLD-04`, `HLD-08`):** `sharedkernel`, `identity`, `workflowdefinition`, `organization`, `audit`.
- **Blocked from LLD:** `organizationdiscovery` (requires PO approval on `HLD-05`, `HLD-07`, `HLD-09`, `OD-1`–`OD-6`), `attachments`/Document Ingestion (requires `HLD-06` storage & AV engine selection), `platform`/`dashboards` (require decoupling/read-model design), `sla`/`notifications` background execution (requires `HLD-05`/`HLD-10` worker topology decision).

---

## 23. Open Architectural Decisions

1. **Product Owner Sign-Off Required:** `HLD-01` through `HLD-10`, plus `OD-1`–`OD-6` and `AD-01`–`AD-11` (Report 13).
2. **Infrastructure Selections Required Before `M3`/`M4` LLD:**
   - Object storage provider (`S3` vs. `MinIO` vs. local-dev adapter).
   - Malware scanner engine (`ClamAV` daemon vs. managed scanner API).
   - Primary LLM provider behind `BlueprintAnalyzer`.
   - Single-container vs. separate `flownexus-worker` deployment + Redis for distributed `LoginRateLimiter`.
3. **Policy Clarifications:** `AD-11` exception expiry duration and `LEGACY_GRANDFATHERED` exact backfill predicate (`OD-5`).

---

## 24. Recommended Next Steps

1. **Product Owner Review:** Review and explicitly approve/modify `HLD-01`–`HLD-10` and `AD-01`–`AD-11`.
2. **M0 Security Remediation (First Implementation Phase After Approval):** Implement `AuthorizationScopeEvaluator`, fix the 3 verified authorization gaps (`WorkflowDefinitionService`, `OrganizationStructureService.renameDepartment`, `EmployeeController` list endpoints), bump `tokenVersion` on role mutations, and fix `InvitationService` (`teamId`, `Organization::isActive`, `setPrimaryMembership`).
3. **Infrastructure Decision Sign-Off:** Lock object storage, malware scanner, LLM provider, and worker deployment topology before starting `M3`/`M4` LLD.
