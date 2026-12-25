# 15 — FlowNexus Target High-Level Design (HLD) Specification

- **Document:** FlowNexus Target HLD Specification  
- **Version:** `2.0`  
- **Status:** `PROPOSED — PENDING PRODUCT OWNER APPROVAL`  
- **Revision Summary:** Targeted architectural consistency corrections (Version 2)  
- **Baseline:** Reports `01`–`14` (`apps/api`, `apps/web`, `infra/`, Flyway `V1`–`V13`)  
- **Technology Baseline:** Java 21, Spring Boot 3.3.5, Spring Security, Spring Data JPA / Hibernate, PostgreSQL 16, Flyway, JJWT `0.12.6`, React 18, TypeScript, Vite

### Revision History
| Version | Status | Summary of Changes |
|---|---|---|
| `1.0` | Superseded | Initial 22-section Target HLD specification with 12 Mermaid diagrams, `HLD-01`–`HLD-10`, `M0`–`M5` plan, and `LLD-01`–`LLD-09` decomposition. |
| `2.0` | `PROPOSED — PENDING PO APPROVAL` | Applied 12 mandatory corrections: clarified `organizations` vs. `organization_settings` ownership & removed `platform`↔`identity` cycle; moved concrete `AuthorizationScopeEvaluator` out of `sharedkernel` into `identity`; added 3-category invitation gate matrix (`New`, `LEGACY_GRANDFATHERED`, `PENDING_ACTIVATION`); moved durable job foundation into `M3` before/with scanning; fixed PostgreSQL `FOR UPDATE SKIP LOCKED` query order; unified 5 job states; aligned 6-state malware scanner (`QUARANTINED`, `SCANNING`, `SCAN_RETRY_PENDING`, `SCAN_FAILED`, `REJECTED`, `CLEAN`) with immutable version+hash binding; separated AI transient retry vs. fail-closed validation & fallback; evaluated scope-assignment FK alternatives and recommended typed nullable FK columns; completed entity publication order; refined backup restore drills, liveness/readiness, and V1 metrics; qualified repository-evidence wording; and aligned `OD`/`AD`→`HLD`→`LLD`→`Phase` traceability. |

> **Evidence & Status Legend:**  
> - `[EXISTING]` — Verified in `apps/api`, `apps/web`, `infra/`, or Flyway `V1`–`V13` (per Report 14).  
> - `[TARGET]` — Proposed target architecture to be designed in LLD and implemented after approval.  
> - `[PROPOSED — PO APPROVAL REQUIRED]` — Decision requiring explicit Product Owner sign-off.  
> - `[NOT VERIFIED]` — External/runtime assumption or value not verified in repository code.

---

## Section 1 — Executive Summary

FlowNexus is a multi-tenant, industry-independent enterprise workflow management SaaS platform enabling organizations across diverse industries (Manufacturing, IT/Software, Healthcare, Education, Retail, Logistics, Finance, and others) to model their organizational structures, custom RBAC roles, and multi-stage approval workflows without hardcoded industry templates.

### Architectural Goals
1. **Strict Multi-Tenant Isolation:** Enforce tenant boundaries at both the application context (`TenantContext`) and PostgreSQL database schema layers (composite tenant-consistent foreign keys).
2. **Defense-in-Depth Scoped Authorization:** Transition from coarse endpoint gating and global permission unions to centralized `AuthorizationScopeEvaluator` enforcing `Tenant + Permission + Role Scope + Resource Ownership`.
3. **Industry-Independent Configurability:** Support flat/departmentless organizations alongside hierarchical multi-unit enterprises (Business Units, Branches, Locations, Departments, Teams, Designations, Employee Categories, Department Relationships).
4. **AI-Assisted Discovery Under Human Control:** Provide a guided Organization Discovery Wizard and secure policy-document ingestion pipeline where AI outputs are strictly advisory proposals requiring explicit human review and approval before publication.
5. **Durable Asynchronous Execution & Operational Readiness:** Introduce database-backed durable job processing, transactional outbox/SLA scheduling, and observable health/metrics endpoints without premature distributed-systems complexity.

### Existing Architectural Limitations (Verified in Report 14)
- `AuthService.resolvePermissions()` unions permissions globally; `TenantUserRole.departmentId` (`V9`) is ignored at runtime.
- Three controller/service authorization gaps (`WorkflowDefinitionController`/`Service`, `OrganizationController.renameDepartment`, `EmployeeController` list endpoints).
- `RbacService.assignRoleToUser` and `IdentityUserService.replaceUserRoles` do not bump `tokenVersion`.
- `V2` `NOT NULL` constraints on `invitations` and `membership_history` block flat organizations; `InvitationService` skips `teamId` validation, `Organization::isActive` check, and `setPrimaryMembership` on acceptance.
- Downstream tables use independent single-column FKs rather than composite `(tenant_id, id)` tenant-consistent FKs.
- Within the inspected repository scope and search patterns documented in Report 14, no async/scheduled job workers, blob storage adapters, malware scanner integrations, or AI provider clients were identified, and `platform` ↔ `identity` cyclic coupling plus `dashboards` entity coupling exist today.

### What This HLD Establishes
This specification defines the complete target component, security, data, discovery, document-ingestion, AI, async worker, workflow, deployment, observability, threat-model, and phased delivery architecture (`M0`–`M5`) required to unblock Low-Level Design (`LLD-01` through `LLD-09`).

---

## Section 2 — Scope and Non-Goals

### In Scope
- **Functional Scope:** Platform Super Admin tenant provisioning; Org Admin activation; guided Organization Discovery (questionnaire + policy documents); AI-assisted Blueprint generation with deterministic fallback; Core & Operational configuration versioning; employee invitations/lifecycle; custom RBAC; workflow authoring and version-pinned execution; SLA tracking; notifications; audit trail.
- **Technical Scope:** Modular Monolith backend (`apps/api`), React 18 SPA (`apps/web`), PostgreSQL 16 shared-schema database, Flyway migrations, durable DB-backed worker, object storage + malware scanner adapters, provider-agnostic AI adapter.
- **Multi-Tenancy Scope:** Shared PostgreSQL database and shared schema with `tenant_id` isolation and composite tenant-consistent FKs.
- **Organization Configurability:** Flat orgs (`OD-1`) and configurable hierarchical units (`BusinessUnit`, `Branch`, `Location`, `Department`, `Team`, `Designation`, `EmployeeCategory`, `DepartmentRelationship`).
- **Identity & Authorization:** Separate Platform vs. Tenant login, JWT + rotating refresh tokens, `tokenVersion` invalidation, and `AuthorizationScopeEvaluator`.
- **Workflow Management:** Separated `WorkflowDefinition`/`WorkflowVersion` and version-pinned `WorkflowInstance`/`WorkflowTask` runtime.
- **Discovery, AI & Document Ingestion:** Isolated `organizationdiscovery` module, quarantine-first document pipeline, and proposal-only `BlueprintAnalyzer`.
- **Deployment & Operations:** Containerized API + worker capability, trusted reverse-proxy IP handling, structured logging, correlation IDs, health/metrics, and backup/recovery.

### Explicit Non-Goals (Out of Scope for V1)
- Multi-database or schema-per-tenant physical sharding.
- Microservices decomposition or external message brokers (Kafka/RabbitMQ) in V1.
- Many-to-many employee primary unit memberships (`tenant_user_memberships` deferred post-V1 per `AD-11`).
- Autonomous AI modification or publication of tenant configuration/permissions.
- Hardcoded industry-specific department, role, or workflow templates.

---

## Section 3 — Architecture Principles

1. **Multi-Tenant Isolation by Design:** Derive `tenantId` solely from verified server-side JWT `TenantContext`; enforce cross-tenant non-disclosure (`404 Not Found`) and PostgreSQL composite tenant FKs.
2. **Secure-by-Default Authorization:** Deny-by-default on missing or unresolvable scopes; never grant implicit organization-wide access from a `NULL` scope.
3. **Configurable Organization Structures:** Support both flat/departmentless organizations (`OD-1`) and complex multi-unit structures without artificial `"General"` or `"Default"` units.
4. **Modular Monolith First:** Preserve transactional consistency across `organization`, `identity`, `discovery`, and `audit` inside one deployable codebase with ArchUnit-enforced acyclic boundaries.
5. **Database-Backed Consistency:** Use PostgreSQL ACID transactions, `FOR UPDATE SKIP LOCKED` job claiming, and `OutboxEvent` persistence for reliable state transitions.
6. **Human Approval Before Configuration Publication:** Separate AI analysis (`AI_PROPOSED` / `RULE_BASED_FALLBACK`) from human review and `ADMIN_APPROVED` publication (`OD-2`).
7. **AI as an Advisory Component:** Treat AI as untrusted-input-processing proposal generation only—zero direct DB writes, zero permission assignment, fail-closed allowlist validation.
8. **Auditability and Traceability:** Record append-only `AuditEvent` entries with `correlationId`, actor, scope, and provenance for every security, discovery, scan, and lifecycle mutation.
9. **Backward Compatibility:** Grandfather pre-existing `ACTIVE` organizations (`LEGACY_GRANDFATHERED`, `OD-5`) and preserve version-pinned in-flight `WorkflowInstance`s.
10. **Fail-Safe Behavior:** Scanner outages, AI timeouts, invalid schemas, and missing scopes fail closed (quarantined, validation-failed, or `403`).
11. **Provider Independence:** Abstract object storage (`DocumentStorageAdapter`), malware scanning (`MalwareScannerAdapter`), email (`EmailService`), and AI (`BlueprintAnalyzer`) behind ports.

---

## Section 4 — System Context Architecture

```mermaid
flowchart TB
  PSA["Platform Super Admin"] -->|HTTPS| WEB["React 18 Frontend (apps/web) [EXISTING]"]
  TOA["Tenant Org Admin"] -->|HTTPS| WEB
  DM["Department Manager"] -->|HTTPS| WEB
  EMP["Employee"] -->|HTTPS| WEB

  WEB -->|JSON + Bearer JWT / fn_refresh Cookie| LB["Reverse Proxy (Trusted X-Forwarded-For) [TARGET]"]
  LB --> API["FlowNexus Spring Boot API (apps/api) [EXISTING + TARGET]"]

  API -->|JDBC / Flyway| PG["PostgreSQL 16 (Shared Schema + Jobs) [EXISTING + TARGET]"]
  API -->|SMTP| MAIL["Email Provider (Brevo SMTP) [EXISTING]"]
  API -->|Quarantine Upload / Signed Read| OBJ["Object Storage (S3/MinIO) [TARGET]"]

  WRK["Background Worker (In-Process or Container) [TARGET]"] -->|Claim Jobs / Outbox / SLA| PG
  WRK -->|Fetch Quarantined / Move Clean| OBJ
  WRK -->|Scan Bytes| AV["Malware Scanner (ClamAV / API) [TARGET]"]
  WRK -->|Untrusted Extracted Text| AI["External AI Provider (LLM API) [TARGET]"]
  WRK -->|Outbox Emails| MAIL
```

### Component Responsibilities & Trust Boundaries
- **Actors (`Platform Super Admin`, `Tenant Org Admin`, `Department Manager`, `Employee`):** Untrusted external callers. Authenticated strictly via separate Platform (`/api/platform/auth/login`) or Tenant (`/api/auth/login`) boundaries.
- **React Frontend (`apps/web` [EXISTING]):** Untrusted client presentation layer; holds access JWT in memory (`AuthContext.tsx`) and relies on backend enforcement for all authorization.
- **Reverse Proxy (`[TARGET]`):** Terminates TLS and strips/overwrites untrusted `X-Forwarded-For` headers before forwarding to `apps/api`.
- **Spring Boot API (`apps/api` [EXISTING + TARGET]):** Authoritative trust boundary for authentication, `TenantContext`, `AuthorizationScopeEvaluator`, validation, and ACID state transitions.
- **PostgreSQL 16 (`[EXISTING + TARGET]`):** System of record for tenant data, audit logs, durable jobs, and outbox events.
- **Email Provider (`[EXISTING]`):** Outbound transactional email delivery (activation, verification, password reset, notifications).
- **Object Storage, Malware Scanner, AI Provider, Background Worker (`[TARGET]`):** Proposed external/background components not present in the current repository. Object storage and AI providers are treated as untrusted external boundaries for content/output validation.

---

## Section 5 — Target Component Architecture

### Modular Monolith Target Structure
FlowNexus retains its 11 existing domain modules plus `sharedkernel` and introduces `organizationdiscovery` (`[TARGET]`):

```mermaid
flowchart TD
  SK["sharedkernel (Security Contracts, AuthZ SPI, Storage/Scan Ports, Exceptions, Web)"]
  AUD["audit (Append-Only Audit Trail)"]
  NOTIF["notifications (Notifications + Outbox Poller)"]
  ID["identity (Users, Auth, JWT, RBAC, Concrete AuthorizationScopeEvaluator)"]
  ORG["organization (Depts, Teams, BUs, Branches, Locations, Invites, OrgSettings)"]
  DISC["organizationdiscovery (Wizard, Docs, Jobs, Blueprints, Versions) [TARGET]"]
  PLAT["platform (PlatformAccounts, Org Aggregate Provisioning & Activation, SupportAccess)"]
  WFDEF["workflowdefinition (Definitions, Versions, Phases, Rules)"]
  WFRUN["workflowruntime (Instances, Tasks, Parallel Branches)"]
  SLA["sla (Policies, Trackers, Scheduled Evaluation)"]
  ATT["attachments (Workflow Attachments + Storage Port)"]
  BILL["billing (Subscriptions, Invoices)"]
  DASH["dashboards (Read-Only Query Facades)"]

  PLAT --> ORG
  PLAT --> AUD
  PLAT --> NOTIF
  ID --> PLAT
  ID --> AUD
  ORG --> ID
  ORG --> AUD
  DISC --> ORG
  DISC --> ID
  DISC --> AUD
  DISC --> SK
  WFDEF --> ID
  WFDEF --> AUD
  WFRUN --> WFDEF
  WFRUN --> ID
  WFRUN --> ORG
  WFRUN --> SLA
  WFRUN --> NOTIF
  WFRUN --> AUD
  SLA --> NOTIF
  ATT --> WFRUN
  ATT --> SK
  BILL --> PLAT
  BILL --> AUD
  DASH --> PLAT
  DASH --> ORG
  DASH --> WFRUN
  DASH --> SLA
  DASH --> ID
```

### Resolving Current Coupling & Boundary Violations (Correction 1)
1. **Single Authoritative Ownership of `organizations` & Separation of Concerns:**
   - **`platform` owns the `Organization` aggregate (`organizations`, `organization_activation_tokens`)** for platform-level provisioning, lifecycle status (`PENDING_ACTIVATION`, `ACTIVE`, `SUSPENDED`), and activation.
   - **`organization` owns tenant-scoped structural configuration (`organization_settings`, `departments`, `teams`, `business_units`, `branches`, `locations`, `designations`, `employee_categories`, `department_relationships`, `membership_history`, `invitations`)** and never mutates `organizations` lifecycle state directly.
   - **`identity` owns authentication, `TenantUser`, RBAC roles/permissions, and scope assignments**, reading tenant/organization active status via an explicit `OrganizationStatusPort` contract exposed by `platform` (zero direct `PlatformAccount` or `PlatformOrganizationService` entity imports).
2. **Acyclic Dependency Direction (`platform` → `organization`/`audit`/`notifications`; `identity` → `platform` read port / `audit`):**
   - Break the current `platform` ↔ `identity` cycle: `platform` must **not** import `identity` (`IdentityUserService`, `LoginRateLimiter`, `TenantUser`). Instead, during organization activation (`PlatformOrganizationService.completeOrganizationActivation`), `platform` calls a dedicated `TenantAdminOnboardingPort` (implemented by `identity` or orchestrated via an application-level onboarding facade) or emits an activation command/contract without importing `identity` domain entities, **or** `platform` depends on `identity` contracts while `identity` depends only on `sharedkernel` `OrganizationStatusPort` (preferred: `identity` depends on `sharedkernel` `OrganizationStatusPort` implemented by `platform`, and `platform` depends on `identity`'s `TenantAdminProvisioningPort` — zero cycle at compile time).
   - **Preferred Final Dependency Direction:** `sharedkernel` (leaf) ← `audit`, `notifications` ← `platform` (implements `OrganizationStatusPort`) ← `identity` (uses `OrganizationStatusPort`, never imported by `platform`) ← `organization` ← `organizationdiscovery` / `workflowruntime`. For initial Org Admin creation during `activate-organization`, `AuthController`/application onboarding facade coordinates `platform.activateOrganization()` + `identity.createInitialOrgAdmin()`, keeping `platform` and `identity` strictly acyclic!
3. **Eliminate Cross-Module JPA Entity Leakage & Enforce via ArchUnit:** Modules expose DTOs/application service interfaces rather than allowing `dashboards`, `workflowruntime`, or `attachments` to import internal `@Entity` classes. Extend `ModuleBoundaryTest` with `slices().matching("com.flownexus.modules.(*)..").should().beFreeOfCycles()`.

### Module Responsibility Matrix (All 13 Modules)

| Module | Responsibility & Owned Capabilities | Data Ownership | Public Interfaces | Allowed Dependencies | Forbidden Direct Dependencies | Events / Contracts Exposed | Security Responsibilities |
|---|---|---|---|---|---|---|---|
| `sharedkernel` | Cross-cutting security context, `AuthorizationEvaluator` **contract/SPI**, `ScopeDescriptor`, storage/scanner ports, correlation, exceptions, mail | None | `TenantContext`, `AuthorizationEvaluator` (interface), `OrganizationStatusPort` (interface), `DocumentStorageAdapter`, `MalwareScannerAdapter`, `EmailService` | None (JDK/Spring only) | All `modules.*` | Ports & domain exceptions | Derive `tenantId` from JWT; provide `ScopeDescriptor` & `AccessDeniedException` |
| `identity` | Auth, JWT/refresh tokens, email verification, RBAC roles/permissions, **concrete `AuthorizationScopeEvaluator`** | `tenant_users`, `roles`, `permissions`, `role_permissions`, `tenant_user_roles`, `tenant_user_role_scopes` `[TARGET]`, `refresh_tokens`, `revoked_tokens`, `password_reset_tokens`, `email_verification_tokens` | `AuthService`, `IdentityUserService`, `RbacService`, `AuthorizationScopeEvaluator` (concrete bean) | `sharedkernel`, `audit` | `platform` concrete services, `workflowruntime`, `organization` | `TokenRevoked`, `RolePermissionsUpdated` | Verify `tokenVersion`; bump `tokenVersion` on role/scope change; enforce `AuthorizationScopeEvaluator` |
| `organization` | Tenant org structure, invitations, primary membership, org settings | `organization_settings`, `departments`, `teams`, `membership_history`, `invitations`, `business_units` `[T]`, `branches` `[T]`, `locations` `[T]`, `employee_categories` `[T]`, `designations` `[T]`, `department_relationships` `[T]` | `OrganizationStructureService`, `InvitationService`, `EmployeeLifecycleService` | `sharedkernel`, `identity` (onboarding/read/authz), `audit` | `workflowruntime`, `organizationdiscovery`, `platform` internals | `MembershipChanged`, `OrgStructureUpdated` | Validate 5-case membership matrix; enforce `CORE == APPROVED` / `LEGACY_GRANDFATHERED` invite gate |
| `organizationdiscovery` `[TARGET]` | Guided setup wizard, policy doc ingestion, async blueprint jobs, review/approval, Core/Op versioning | `discovery_sessions`, `discovery_answers`, `discovery_documents`, `blueprint_analysis_jobs`, `architecture_blueprints`, `configuration_versions`, `configuration_exceptions` | `DiscoverySessionService`, `DiscoveryDocumentService`, `BlueprintReviewService`, `ConfigurationPublicationService` | `sharedkernel`, `organization`, `identity`, `audit` | `workflowruntime`, `billing` | `CoreConfigurationApproved`, `BlueprintJobCompleted` | Quarantine/scan gate; fail-closed AI allowlist; single-Org-Admin / PO exception gates |
| `platform` | Platform accounts, **authoritative `Organization` aggregate** (provisioning, activation, suspension), support access | `platform_accounts`, `platform_role_assignments`, `organizations`, `organization_activation_tokens`, `support_access_sessions` | `PlatformOrganizationService`, `SupportAccessService`, `OrganizationStatusPort` (impl) | `sharedkernel`, `audit`, `notifications` | `identity` (no reverse dependency), `workflowruntime` internals | `OrganizationActivated`, `OrganizationSuspended` | Enforce `SCOPE_PLATFORM` + `ROLE_PLATFORM_SUPER_ADMIN`; never leak into tenant scope |
| `workflowdefinition` | Versioned workflow authoring, phases, form fields, routing conditions | `workflow_definitions`, `workflow_versions`, `workflow_phases`, `workflow_form_fields`, `workflow_conditions` | `WorkflowDefinitionService` | `sharedkernel`, `identity` (`AuthorizationEvaluator`), `audit` | `workflowruntime`, `organizationdiscovery` | `WorkflowVersionPublished` | Enforce `ORG_ADMIN` / `DEPT_MANAGER` (own dept) / `WORKFLOW_MANAGE` on mutations |
| `workflowruntime` | Version-pinned workflow execution, task queues, parallel branches, reassignments | `workflow_instances`, `workflow_tasks`, `workflow_instance_history`, `workflow_parallel_branches`, `task_reassignment_history` | `WorkflowRuntimeService`, `QueueQueryService` | `sharedkernel`, `workflowdefinition` (read DTOs), `organization` (read), `identity`, `sla`, `notifications`, `audit` | `organizationdiscovery`, `platform` | `WorkflowSubmitted`, `TaskAssigned`, `WorkflowCompleted` | Enforce `AuthorizationScopeEvaluator` on view/claim/approve/reassign |
| `attachments` | Workflow instance attachments via storage/scanner ports | `attachments` | `AttachmentService` | `sharedkernel`, `workflowruntime` (read), `identity` (`AuthorizationEvaluator`), `audit` | `organizationdiscovery` | `AttachmentScanned` | Signed download URLs; `CLEAN` gate; instance access check |
| `notifications` | In-app notifications & transactional outbox delivery | `notifications`, `outbox_events` | `NotificationService`, `OutboxDispatcher` `[TARGET]` | `sharedkernel` | All domain business logic | `OutboxEventDispatched` | Tenant-scoped recipient filtering |
| `audit` | Append-only tenant & platform audit ledger | `audit_events` | `AuditService` | `sharedkernel` | All other modules | `AuditEvent` | Immutable append-only storage; strict scope separation |
| `billing` | Tenant subscriptions & invoices | `organization_subscriptions`, `billing_invoices` | `BillingService` | `sharedkernel`, `platform` (read), `audit` | `workflowruntime`, `identity` | `SubscriptionStatusChanged` | `SCOPE_PLATFORM` or `TENANT_ORG_ADMIN` read-only |
| `dashboards` | Aggregated read models for Platform, Org Admin, Dept Manager, Employee | None (read-only) | `DashboardService` | Read-only DTO facades from `platform`, `organization`, `workflowruntime`, `sla`, `identity` | Direct `@Entity` mutation or repo writes | Dashboard DTOs | Enforce caller's `AuthorizationScopeEvaluator` / `NULL`-dept denial |
| `sla` | SLA policies, task/instance trackers, scheduled evaluation | `sla_policies`, `sla_trackers` | `SlaService`, `SlaScheduler` `[TARGET]` | `sharedkernel`, `notifications` | `workflowruntime` internals | `SlaReminded`, `SlaBreached` | Tenant-scoped evaluation & policy updates |

---

## Section 6 — Authentication and Authorization Architecture

### Target Authentication Model
1. **Separate Login Boundaries (`[EXISTING]`):**
   - **Tenant:** `POST /api/auth/identify-organization` → `POST /api/auth/login` (`LoginPage.tsx`).
   - **Platform:** `POST /api/platform/auth/login` (`PlatformLoginPage.tsx`).
   - **Rate Limiting (`[EXISTING]` -> `[TARGET]`):** `LoginRateLimiter` (`20/min` identifier, `40/min` IP) must ignore spoofed `X-Forwarded-For` headers unless received from a configured trusted reverse proxy (`[TARGET]`).
2. **Email Verification Policy (`[PROPOSED — PO APPROVAL REQUIRED]`):** Currently `AuthService.loginTenant` checks `TenantUser::isActive` (`L128–134`) but not `isEmailVerified()`. Target HLD recommends requiring `isEmailVerified == true` (or explicit grace policy) for non-admin invited/activated users, subject to PO confirmation.
3. **Access JWT & Refresh Token Rotation (`[EXISTING]`):**
   - Access JWT (30m TTL, HMAC-SHA) carries `jti`, `sub`, `scope` (`PLATFORM`|`TENANT`), `tenantId`, `orgId`, `email`, `roles`, `tv` (`tokenVersion`).
   - Refresh token (7d TTL, 32-byte `SecureRandom`, SHA-256 hashed in `refresh_tokens`) rotates on every `/api/auth/refresh` with family-wide revocation on reuse (`TOKEN_REUSE_DETECTED`).
4. **Per-Request `tokenVersion` & Immediate Revocation (`[EXISTING]` + `[TARGET]`):**
   - `JwtAuthenticationFilter` validates `revoked_tokens` (`jti`), `Organization::isActive`, `TenantUser::isActive`, and `user.tokenVersion == jwt.tv` on every request (`[EXISTING]`).
   - **Target Fix (`[TARGET]`):** `RbacService.assignRoleToUser`, `IdentityUserService.replaceUserRoles`, role-permission updates (`OD-6`), and scope-assignment changes **must** invoke `TenantUser.bumpTokenVersion()` + revoke refresh tokens so stale JWT claims are rejected immediately (`401`).

### Target `AuthorizationScopeEvaluator` Architecture (`[TARGET]` — Corrections 2 & 9)
- **Contract vs. Concrete Evaluator Ownership:**
  - `sharedkernel` owns only the **`AuthorizationEvaluator` interface**, `AuthenticatedPrincipal`, `ResourceTargetDescriptor`, `ScopeType`, and `AccessDeniedException` (no repository or module dependencies).
  - **`identity` owns the concrete `AuthorizationScopeEvaluator` bean**, because `identity` already owns `TenantUser`, `Role`, `Permission`, `TenantUserRole`, and scope-assignment tables. Domain services (`organization`, `workflowdefinition`, `workflowruntime`, `attachments`, `organizationdiscovery`) depend on `sharedkernel`'s `AuthorizationEvaluator` contract (zero reverse dependencies or cycles).
- Every resource-level service method must call `authorizationEvaluator.requireAccess(principal, requiredPermission, targetResource)`—controllers and services must not implement independent conflicting authorization rules:
1. **Authorization Input:** `(AuthenticatedPrincipal, permissionCode, ResourceTargetDescriptor)`.
2. **Tenant Resolution:** `TenantContext.requireTenantId()` from verified JWT (never client headers/params).
3. **User Identity & Membership:** Load persisted `TenantUser` (`primaryDepartmentId`, `primaryTeamId`) and active `TenantUserRole` + scope-assignment rows.
4. **Role & Permission Resolution:** Resolve `Role` -> `RolePermission` -> `Permission` per role assignment (preserving assignment-to-permission binding rather than flattening into a global union).
5. **Scope Resolution:** Evaluate bound scopes (`ORGANIZATION`, `DEPARTMENT`, `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `RESOURCE`, `ASSIGNED_ONLY`).
6. **Resource Attribute Resolution:** Load target resource's `tenantId`, `departmentId`, `teamId`, `branchId`, `locationId`, `businessUnitId`, `requesterId`, `assigneeId` from persisted DB entities—never from request DTOs.
7. **Decision Evaluation:**
   - First verify `target.tenantId.equals(principal.tenantId())` — mismatch throws `ResourceNotFoundException` (`404`).
   - Succeed **only if** at least one active `TenantUserRole` assignment both grants `requiredPermission` **and** has a bound scope covering the target's attributes.
8. **Deny-by-Default Behavior:** If scope attributes on the assignment or target resource are `NULL`/unresolvable (except explicit `ORGANIZATION`-wide admin roles), **deny (`403 Forbidden`)**. A `NULL` `departmentId` or `NULL` scope **never** grants organization-wide access.
9. **Audit Behavior:** Emit `AuditEvent` (`ACCESS_DENIED` / `PRIVILEGED_ACTION`) via `AuditService` on security denials and sensitive mutations.

### Scalable Scope-Assignment Data Model & FK Integrity (`[TARGET]` — Correction 9)
`TenantUserRole.departmentId` (`V9`) cannot represent `TEAM`, `BRANCH`, `LOCATION`, `BUSINESS_UNIT`, or `ASSIGNED_ONLY`. Three alternatives were evaluated:

| Approach | PostgreSQL FK Integrity | Tenant Consistency | Extensibility | Query & JPA Complexity |
|---|---|---|---|---|
| **A. Generic polymorphic `scope_entity_id`** | **None** — cannot enforce DB FKs to multiple tables | Application-only | High (no DDL) | Low |
| **B. Typed nullable FK columns** (`department_id`, `team_id`, `branch_id`, `location_id`, `business_unit_id`, `resource_id`) on `tenant_user_role_scopes` | **Full DB FK integrity** via composite `(tenant_id, <unit>_id)` + `CHECK` constraint matching `scope_type` | **DB-enforced** | Medium (1 nullable col per new unit type) | Low-Medium (single table, simple JPA) |
| **C. Separate scope-assignment tables per type** | Full DB FK integrity | DB-enforced | Low (many joins/tables) | High (UNION/multi-repo) |

- **Recommended V1 Target Approach:** **Option B (Typed nullable FK columns on `tenant_user_role_scopes`)** with `UNIQUE (tenant_id, id)` on parent org tables, composite tenant FKs (`FOREIGN KEY (tenant_id, department_id) REFERENCES departments(tenant_id, id)`, etc.), and a `CHECK` constraint enforcing that:
  - `ORGANIZATION`: all typed entity FKs are `NULL` (grants tenant-wide access within `tenant_id` only).
  - `ASSIGNED_ONLY`: all typed entity FKs are `NULL` (authorizes only when `target.requesterId == principal.actorId` or `target.assigneeId == principal.actorId`).
  - `RESOURCE`: `resource_type` + `resource_id` must be non-null (service verifies target ownership/ID match).
  - `DEPARTMENT`, `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`: the corresponding typed FK column (`department_id`, `team_id`, `business_unit_id`, `branch_id`, `location_id`) **must be `NOT NULL`** (a `NULL` FK for a unit-scoped role is rejected by DB `CHECK` and denied at runtime).
- **V1 Phasing:** **M0** enforces `ORGANIZATION`, `DEPARTMENT` (migrating existing `TenantUserRole.departmentId`), and `ASSIGNED_ONLY`; **M1** adds `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, and `RESOURCE` once those entities exist.

### Role Examples
- **Platform Super Admin:** `SCOPE_PLATFORM` + `ROLE_PLATFORM_SUPER_ADMIN`; restricted to `/api/platform/**`; zero tenant resource access unless via audited `SupportAccessSession`.
- **Organization Admin (`ROLE_TENANT_ORG_ADMIN`):** Explicit `ORGANIZATION` scope within own `tenantId` only.
- **Department Manager (`ROLE_TENANT_DEPT_MANAGER`):** `DEPARTMENT` scope bound to specific `departmentId`; denied (`403`) if `primaryDepartmentId` / scope is `NULL`.
- **Team Supervisor:** `TEAM` scope bound to specific `teamId` (within its `departmentId`).
- **Employee:** `ASSIGNED_ONLY` / requester scope (own submitted instances, claimed/assigned tasks).

```mermaid
sequenceDiagram
  autonumber
  participant C as Client (JWT)
  participant F as JwtAuthenticationFilter
  participant CTL as Controller (@PreAuthorize)
  participant SVC as Domain Service
  participant ASE as AuthorizationScopeEvaluator [TARGET]
  participant DB as PostgreSQL

  C->>F: Request + Bearer JWT
  F->>DB: Check revoked_tokens, Org.isActive, User.isActive & tokenVersion
  F-->>CTL: Populate SecurityContext (Coarse Authorities)
  CTL->>SVC: Invoke Operation
  SVC->>DB: Load Persisted Target Entity
  SVC->>ASE: requireAccess(principal, permissionCode, target)
  ASE->>ASE: Check target.tenantId == principal.tenantId (else 404)
  ASE->>DB: Load TenantUserRole + Scopes + Persisted Membership
  ASE->>ASE: Match (Role grants Permission AND Scope covers Target)
  alt Valid Match
    ASE-->>SVC: Permit
    SVC-->>C: 200 OK
  else Missing Scope / NULL Dept Manager / Mismatch
    ASE-->>SVC: AccessDeniedException + AuditEvent
    SVC-->>C: 403 Forbidden
  end
```

---

## Section 7 — Organization and Membership Architecture

### Configurable Organization Model (`[EXISTING]` + `[TARGET M1]`)
- **Core Entities:** `Organization` (`[EXISTING V1/V12]`), `Department` (`[EXISTING V2]`), `Team` (`[EXISTING V2]`), `BusinessUnit` (`[TARGET]`), `Branch` (`[TARGET]`), `Location` (`[TARGET]`, optional `branch_id` parent), `Designation` (`[TARGET]`), `EmployeeCategory` (`[TARGET]`), `DepartmentRelationship` (`[TARGET]`).
- **Strict Concept Separation:**
  - `Designation` = HR job title (never grants RBAC permissions).
  - `Role` + `ScopeAssignment` = authorization responsibility.
  - `EmployeeCategory` = employment type (Full-Time, Contract, etc.).
  - `DepartmentRelationship` = organizational dependency (upstream/downstream/handoff with cycle detection).
  - `WorkflowPhase` / `WorkflowCondition` = business process routing sequence.

### V1 Single-Primary Membership & 5-Case Validation Matrix (`[PROPOSED — PO APPROVAL REQUIRED]`)
In V1 (`AD-11` / `OD-4`), `TenantUser` stores at most one `primary_department_id` and one `primary_team_id` (both nullable `UUID`s in `V1:38–39`). Mandatory multi-unit employee membership (`emp_multi_unit_membership = true`) is **`UNSUPPORTED_IN_V1`** and blocks Core publication unless a governed Product Owner exception is recorded.

| `primary_department_id` | `primary_team_id` | Expected Result |
|---|---|---|
| `NULL` | `NULL` | **Valid** — flat / departmentless organization (`OD-1`) |
| Present | `NULL` | **Valid** — department without team |
| Present | Matching team | **Valid** — team belongs to selected department (`team.departmentId == departmentId`, same `tenantId`) |
| `NULL` | Present | **Invalid** — rejected by service & invitation validation |
| Present | Team from another department | **Invalid** — rejected by service & invitation validation |

### Flat Organization Support (`OD-1`)
- Alter `invitations.department_id`, `invitations.team_id`, `membership_history.department_id`, and `membership_history.team_id` (`V2:40–60`) to nullable.
- Remove `@NotNull` on `EmployeeController.InviteRequest.teamId`; enforce `hasDepartments` / `hasTeams` dynamically from tenant `OrganizationSettings` without creating artificial `"General"` or `"Default"` units.
- Fix `InvitationService.acceptInvitation` to verify `Organization::isActive` and call `invitedUser.setPrimaryMembership(departmentId, teamId, now)`.

---

## Section 8 — Tenant Data Isolation Architecture

### Logical Filtering vs. Database-Enforced Integrity
- **Logical Filtering (`[EXISTING]`):** `TenantContext.requireTenantId()` + `findByIdAndTenantId(...)` prevents cross-tenant reads/writes in application code, **provided** no developer misses a `tenantId` predicate (note: `IdentityUserService.listByTenantId` currently filters `findAll()` in memory and must be replaced with a DB query).
- **Database-Enforced Integrity (`[TARGET]`):** Independent single-column FKs (e.g., `branch_id -> branches(id)`) allow PostgreSQL to accept a row linking Tenant A's `Location` to Tenant B's `Branch`. Target HLD mandates **composite tenant-consistent FKs**.

### Composite Foreign Key & Domain-Specific Uniqueness Rules (`[TARGET]`)
1. **Parent Composite Keys:** Add `UNIQUE (tenant_id, id)` on parent tables (`organizations`, `branches`, `departments`, `discovery_sessions`, `configuration_versions`, etc.).
2. **Composite Tenant FKs:**
   - `locations`: `FOREIGN KEY (tenant_id, organization_id) REFERENCES organizations(tenant_id, id)` and `FOREIGN KEY (tenant_id, branch_id) REFERENCES branches(tenant_id, id)` (`MATCH SIMPLE` allows `branch_id IS NULL` while blocking cross-tenant `branch_id`).
   - `teams`: `FOREIGN KEY (tenant_id, department_id) REFERENCES departments(tenant_id, id)`.
   - `department_relationships`: `FOREIGN KEY (tenant_id, source_department_id)` and `(tenant_id, target_department_id) REFERENCES departments(tenant_id, id)`.
   - `discovery_answers`, `discovery_documents`, `blueprint_analysis_jobs`: `FOREIGN KEY (tenant_id, session_id) REFERENCES discovery_sessions(tenant_id, id)`.
   - `architecture_blueprints`: `FOREIGN KEY (tenant_id, configuration_version_id) REFERENCES configuration_versions(tenant_id, id)`.
3. **Domain-Specific Uniqueness (No Blanket `code` Columns):**
   - Coded entities (`business_units`, `branches`, `locations`, `employee_categories`, `designations`): `UNIQUE (tenant_id, code)`.
   - `department_relationships`: `UNIQUE (tenant_id, source_department_id, target_department_id, relationship_type)`.
   - `discovery_answers`: `UNIQUE (tenant_id, session_id, question_key)`.
   - `blueprint_analysis_jobs`: `UNIQUE (tenant_id, idempotency_key)` + active-job constraint per `(tenant_id, session_id)`.
   - `configuration_versions`: `UNIQUE (tenant_id, configuration_scope, version_number)`.
4. **Migration Strategy:** Forward-only additive Flyway migrations verified against **real PostgreSQL 16** (`PostgresV*VerificationTest`) with pre-migration `pg_dump -Fc` backups.

```mermaid
flowchart LR
  JWT["Verified JWT (tenantId)"] --> TC["TenantContext.requireTenantId()"]
  TC --> REPO["Tenant-Scoped JPA Query"]
  REPO --> PG["PostgreSQL 16"]
  subgraph PG_INTEG["DB-Enforced Composite Integrity [TARGET]"]
    ORG["organizations UNIQUE (tenant_id, id)"]
    BR["branches UNIQUE (tenant_id, id)"]
    LOC["locations FK (tenant_id, organization_id) & FK (tenant_id, branch_id)"]
    ORG --> LOC
    BR --> LOC
  end
```

---

## Section 9 — Organization Discovery Architecture

### End-to-End Discovery & Publication Lifecycle (`[TARGET]` — Corrections 3 & 10)
1. **Session Creation:** Activated Org Admin starts a `DiscoverySession` (`CORE` and `OPERATIONAL` tracks). Legacy `ACTIVE` orgs are backfilled as `LEGACY_GRANDFATHERED` (`OD-5`).
2. **Questionnaire & Documents:** Admin answers structured/free-text questions (`discovery_answers`) and uploads policy documents (`discovery_documents`).
3. **Document Extraction & AI Analysis:** `CLEAN` documents undergo sandboxed text extraction; `blueprint_analysis_jobs` executes `BlueprintAnalyzer` (or deterministic `RuleBasedBlueprintAnalyzer` on failure/offline).
4. **Blueprint Generation & Conflict Detection:** Produces `ArchitectureBlueprint` with schema/permission-allowlist validation, detecting conflicts (e.g., `AD-11` mandatory multi-unit membership -> `UNSUPPORTED_IN_V1`) and `NEEDS_CLARIFICATION` items.
5. **Admin Review, Modification & Approval (`OD-2` `[PROPOSED]`):** Single designated Org Admin resolves all `NEEDS_CLARIFICATION` items and blocking conflicts, reviews role-permission diffs, and approves `CORE` configuration.
6. **Atomic Publication & Materialization Order (Correction 10):** Single `@Transactional` boundary validates and materializes all Core entities in strict dependency order (never leaving partial configuration active):
   1. `OrganizationSettings` (`hasDepartments`, `hasTeams`, etc.)
   2. `BusinessUnit` & `Branch` (validated against `tenant_id` & `organization_id`)
   3. `Location` (validated against `organization_id` and, if present, same-tenant `branch_id`)
   4. `Department`
   5. `Team` (validated against same-tenant `department_id`)
   6. `DepartmentRelationship` (validated against same-tenant source/target departments + cycle-free check)
   7. `Designation` & `EmployeeCategory` (strictly HR/employment metadata — **must not** create or imply RBAC permissions)
   8. `Role`, `RolePermission`, & scope rules (every permission validated against `PermissionRepository` allowlist + explicit human diff confirmation)
   9. Activate `ConfigurationVersion` (`APPROVED`, `v1` immutable), emit `AuditEvent`, and release the `InvitationService` Core gate.

### Organization Category & Invitation Gate Decision Table (Correction 3)

| Organization Category | Existing Users & Login | New Employee Invitations | Reactivated Employees | Role Changes (`vN+1` / `RbacService`) | Wizard / Provenance Rules |
|---|---|---|---|---|---|
| **A. New Org (`ACTIVE`, Core `NOT_STARTED`/`IN_PROGRESS`/`PENDING_REVIEW`)** | Initial Org Admin only | **Blocked (`409 Conflict`)** until `CORE == APPROVED` | N/A (blocked until Core approved) | Org Admin only during setup | Must complete Discovery & Core approval |
| **A2. New Org (`ACTIVE`, `CORE == APPROVED`)** | Allowed | **Allowed** (validated against Core config & 5-case matrix) | **Allowed** | Allowed (`tokenVersion` bumped + diff audited) | `configuration_origin = ADMIN_APPROVED` |
| **B. Legacy Grandfathered (`ACTIVE`, `LEGACY_GRANDFATHERED`)** | **Allowed** (uninterrupted operational access) | **Allowed** (must still satisfy 5-case dept/team & active-org checks) | **Allowed** | Allowed (`tokenVersion` bumped + diff audited) | Backfill **never** claims Wizard completion (`source = MIGRATION_BACKFILL`); future `vN+1` changes follow normal review/approval |
| **C. `PENDING_ACTIVATION` Org** | **Blocked** (no active `TenantUser`s) | **Blocked (`409 Conflict`)** | **Blocked** | **Blocked** | Must complete `/activate-organization` first; activation is distinct from Core approval |

### Provenance Separation (`[TARGET]`)
- **Configuration Origin (`configuration_origin`):** `ADMIN_APPROVED`, `LEGACY_GRANDFATHERED`, `MANUAL`.
- **Analysis Source (`analysis_source`):** `EXPLICIT_ANSWER`, `DOCUMENT_EXTRACTED`, `AI_INFERRED`, `RULE_BASED_FALLBACK`.
- **Review Status (`review_status`):** `PENDING_REVIEW`, `NEEDS_CLARIFICATION`, `ACCEPTED`, `MODIFIED`, `REJECTED`.
- **Version Lifecycle Status (`status`):** `NOT_STARTED`, `IN_PROGRESS`, `PENDING_REVIEW`, `CHANGES_REQUESTED`, `APPROVED`.

```mermaid
sequenceDiagram
  autonumber
  participant OA as Org Admin
  participant API as Discovery API [TARGET]
  participant WRK as Job Worker [TARGET]
  participant AI as BlueprintAnalyzer [TARGET]
  participant DB as PostgreSQL [TARGET]

  OA->>API: Save Questionnaire Answers + Upload Policy Docs
  API->>DB: Persist Answers & QUARANTINED Docs
  OA->>API: POST /discovery/sessions/{id}/analyze
  API->>DB: Insert blueprint_analysis_jobs (PENDING)
  WRK->>DB: Claim Job (FOR UPDATE SKIP LOCKED)
  WRK->>AI: Analyze Answers + CLEAN Extracted Text
  AI-->>WRK: Structured Blueprint JSON (or RULE_BASED_FALLBACK)
  WRK->>WRK: Validate JSON Schema + Fail-Closed Permissions Allowlist
  WRK->>DB: Save Blueprint (PENDING_REVIEW) + Job COMPLETED
  OA->>API: Resolve Clarifications/Conflicts & Approve CORE
  API->>DB: Materialize Org/Roles + Publish Version (APPROVED) + AuditEvent
```

---

## Section 10 — Secure Document Ingestion Architecture

### Pipeline & Invariants (`[TARGET]`)
- **Upload & Validation:** `ROLE_TENANT_ORG_ADMIN` uploads via `discovery_documents`. Enforce tenant ownership, size cap (10 MB/file, session quota), MIME type, and **magic-byte signature** validation.
- **Immutable Object Binding:** Compute **SHA-256 content hash** and store bytes in an isolated quarantine prefix with an **immutable object version ID**.
- **Scanner State Machine (`[TARGET]` — Correction 7):**
  - `QUARANTINED`: Initial state after valid signature/size upload; awaiting scan.
  - `SCANNING`: Actively claimed by a worker for malware scanning.
  - `SCAN_RETRY_PENDING`: Transient scanner error; bounded retry scheduled.
  - `SCAN_FAILED`: Terminal operational failure, invalid verdict, or retry exhaustion; remains quarantined and blocked.
  - `REJECTED`: Malware, magic-byte mismatch, or policy violation; blocked/purged.
  - `CLEAN`: Trusted scanner verdict bound to `storage_key + object_version_id + sha256_hash`.

| Current State | Trigger | Next State | Audit & Side Effects |
|---|---|---|---|
| *(Upload)* | Valid size & magic bytes | `QUARANTINED` | Persist object version + SHA-256; emit `DOC_QUARANTINED` |
| *(Upload)* | Signature / size / policy fail | `REJECTED` | Reject upload; emit `DOC_REJECTED` |
| `QUARANTINED` | Worker claims scan job | `SCANNING` | Record `scan_attempt_count`, `locked_at` |
| `SCANNING` | Trusted clean verdict | `CLEAN` | Bind `(storage_key, object_version_id, sha256_hash)`; emit `DOC_SCAN_CLEAN` |
| `SCANNING` | Malware / policy violation | `REJECTED` | Block extraction; purge/isolate; emit `DOC_SCAN_REJECTED` |
| `SCANNING` | Transient error (`attempt < max`) | `SCAN_RETRY_PENDING` | Schedule exponential backoff; emit `DOC_SCAN_RETRY` |
| `SCANNING` | Terminal error or invalid verdict | `SCAN_FAILED` | Remain quarantined; emit `DOC_SCAN_FAILED` |
| `SCAN_RETRY_PENDING` | Backoff elapsed | `SCANNING` | Increment `scan_attempt_count` |
| `SCAN_RETRY_PENDING` | Retry exhausted | `SCAN_FAILED` | Remain quarantined; emit `DOC_SCAN_FAILED` |
| `SCAN_FAILED` | Authorized Admin re-scan | `QUARANTINED` | Requires `ROLE_TENANT_ORG_ADMIN` + `AuditEvent` (`DOC_RESCAN_REQUESTED`) |
| `CLEAN` | Object replaced (new upload) | `QUARANTINED` | Prior `CLEAN` verdict invalidated immediately; new version + hash required |

- **Mandatory Rules:**
  1. Replacing an uploaded file creates a new `object_version_id` and `sha256_hash` and **invalidates any prior `CLEAN` verdict**.
  2. Extraction **must** verify `scanStatus == CLEAN` and read the exact immutable `(storage_key, object_version_id, sha256_hash)` that was scanned.
  3. Scanner unavailability, timeout, error, or invalid verdict **never** transitions to `CLEAN`.
  4. `SCAN_FAILED` and `REJECTED` content can **never** be extracted.
  5. Parser runs in-memory with strict page, character, and zip-bomb compression-ratio limits.
  6. Configurable retention/purge and `AuditEvent` logging for every state transition.

```mermaid
stateDiagram-v2
  [*] --> QUARANTINED: Valid Size & Magic Bytes
  [*] --> REJECTED: Signature / Size / Policy Fail
  QUARANTINED --> SCANNING: Worker Claims Scan
  SCANNING --> CLEAN: Trusted Clean Verdict + Hash Bound
  SCANNING --> REJECTED: Malware / Invalid Content
  SCANNING --> SCAN_RETRY_PENDING: Transient Error (Attempt < Max)
  SCANNING --> SCAN_FAILED: Terminal Error / Invalid Verdict
  SCAN_RETRY_PENDING --> SCANNING: Bounded Backoff Retry
  SCAN_RETRY_PENDING --> SCAN_FAILED: Retry Exhausted
  SCAN_FAILED --> QUARANTINED: Explicit Admin Re-Scan Only
```

---

## Section 11 — AI Architecture

- **Provider-Agnostic SPI (`BlueprintAnalyzer` `[TARGET]`):** Decouples `organizationdiscovery` from LLM vendors via `ProviderAdapter` implementations plus a deterministic `RuleBasedBlueprintAnalyzer` (`RULE_BASED_FALLBACK`).
- **Prompt & Untrusted-Input Controls:** Uploaded documents and free-text answers are treated as **untrusted input** (prompt-injection risk); delimiters are defense-in-depth only. AI has **zero** DB write tools, **zero** permission-assignment tools, and **zero** publication capability.
- **Retry vs. Fail-Closed Validation & Fallback Policy (Correction 8):**
  - **Transient Provider Failures** (network errors, provider timeout, temporary unavailability, rate limiting): trigger bounded exponential-backoff retries. If retries are exhausted and sufficient validated questionnaire/document input exists, deterministic `RuleBasedBlueprintAnalyzer` (`RULE_BASED_FALLBACK`) may execute.
  - **Invalid AI Output** (invalid JSON, schema violations, unknown permissions, `ROLE_PLATFORM_*`, `RESERVED_SYSTEM_CODES`, or contradictory config): **fail proposal validation closed**, reject that AI proposal, and record a sanitized `failure_reason` + `AuditEvent` (never silently strip invalid permissions and accept the remainder).
  - **Fallback Invariant:** `RULE_BASED_FALLBACK` output must independently pass the exact same strict JSON schema and `PermissionRepository` allowlist validation; neither AI nor fallback may publish configuration.
- **Resilience, Cost & Audit:** Bounded timeouts, token/cost usage tracking per `(tenant_id, job_id)`, PII/secret redaction guidance, and `AuditEvent` logging.

```mermaid
flowchart LR
  IN["Answers + CLEAN Extracted Text (Untrusted)"] --> PA["Prompt Builder (Data Delimiters)"]
  PA --> SPI["BlueprintAnalyzer SPI"]
  SPI -->|Primary| LLM["External LLM Adapter"]
  LLM -->|Transient Failure within Bound| RET["Bounded Retry"]
  RET --> LLM
  RET -->|Retries Exhausted + Valid Input| FB["RuleBasedBlueprintAnalyzer (RULE_BASED_FALLBACK)"]
  LLM -->|Response| VAL["Strict JSON Schema + Fail-Closed Permissions Allowlist"]
  FB -->|Fallback Output| VAL
  VAL -->|Pass| BP["Draft Blueprint Proposal (PENDING_REVIEW)"]
  VAL -->|Invalid JSON / Schema / Unknown or Platform Perm| FAIL["Proposal Rejected (Sanitized Error + Audit)"]
```

---

## Section 12 — Durable Asynchronous Processing Architecture

### Database-Backed Job Architecture (`[TARGET]` — Corrections 4, 5, 6, 12)
Within the inspected repository scope and search patterns documented in Report 14, no corresponding asynchronous or scheduled worker implementation was identified. V1 introduces PostgreSQL-backed durable jobs in **M3** (alongside secure document scanning, before AI integration in **M4**), supporting both `document_scan_jobs` / `blueprint_analysis_jobs` and scheduled `outbox_events` / `sla_trackers` pollers without requiring Kafka or RabbitMQ.

- **Unified 5-State Model (Correction 6):**
  - `PENDING`: waiting for execution (initial or scheduled backoff retry).
  - `PROCESSING`: actively claimed by a worker.
  - `COMPLETED`: successfully completed.
  - `FAILED`: terminal processing failure (non-retryable error or `attempt_count >= max_attempts`).
  - `CANCELLED`: cancelled before successful completion.
  - **Dead-Letter Disposition:** Terminal `FAILED` jobs receive an operational disposition (`resolution_disposition = DEAD_LETTERED`) for operator inspection and manual retry (`FAILED -> PENDING` via authorized operator action + `AuditEvent`), rather than an ambiguous sixth state.
- **PostgreSQL Job Claim Pattern (Correction 5):**
```sql
SELECT id
FROM blueprint_analysis_jobs
WHERE status = 'PENDING'
  AND next_run_at <= NOW()
ORDER BY created_at
LIMIT :batchSize
FOR UPDATE SKIP LOCKED;
```
  1. Selection and transition to `PROCESSING` (setting `locked_by`, `locked_at`, `heartbeat_at`, `lease_expires_at`) occur in **one short transaction**.
  2. **No DB row locks are held** during external AI or malware-scanner I/O calls.
  3. Two workers cannot claim the same active job; `tenant_id` is always server-derived from the job row.
  4. Job results are committed idempotently (verifying job is still `PROCESSING` and not `CANCELLED` or reclaimed).
  5. Crashed workers are recovered via lease expiry (`heartbeat_at < NOW() - lease_timeout` resets to `PENDING` if `attempt_count < max_attempts`, else `FAILED` + `DEAD_LETTERED`).
- **Retry, Backoff & Idempotency:** Retryable errors (timeouts, 5xx, rate limits) use exponential backoff with jitter (`next_run_at = NOW() + base_delay * 2^(attempt_count) + jitter`); non-retryable errors (schema/allowlist failures) transition immediately to `FAILED`. `UNIQUE (tenant_id, idempotency_key)` + active-job constraint per `(tenant_id, session_id)` prevents duplicates.
- **Reliable Outbox Delivery:** Background poller claims `outbox_events` (`PENDING`) via the same `FOR UPDATE SKIP LOCKED` pattern, dispatches emails/notifications, marks `PUBLISHED`, or retries with exponential backoff to `FAILED`.
- **V1 Worker Topology & Evolution Path:** V1 runs the bounded poller either **in-process** (dedicated `ThreadPoolTaskExecutor` via `@EnableScheduling`) or as a **separate Spring profile (`worker`)** using the same JAR, enabling zero-redesign extraction into a dedicated `flownexus-worker` container.

```mermaid
stateDiagram-v2
  [*] --> PENDING: Idempotent Submit
  PENDING --> PROCESSING: Tx Claim (SKIP LOCKED)
  PROCESSING --> COMPLETED: Idempotent Commit
  PROCESSING --> PENDING: Lease Expired or Retryable Error (Attempt < Max)
  PROCESSING --> FAILED: Non-Retryable or Retry Exhausted (DEAD_LETTERED)
  FAILED --> PENDING: Authorized Operator Manual Retry + Audit
  PENDING --> CANCELLED: Admin Cancel
  PROCESSING --> CANCELLED: Cancel Checked Pre-Commit
```

---

## Section 13 — Workflow Architecture

### Preserved Separation & Targeted Fixes (`[EXISTING]` + `[TARGET]`)
- **Preserved Core (`[EXISTING V3–V5]`):** `WorkflowDefinition` (`DRAFT`/`PUBLISHED`/`ARCHIVED`) and `WorkflowVersion` remain strictly separated from `WorkflowInstance` and `WorkflowTask`. Submitted instances pin `workflowVersionId` (`WorkflowRuntimeService.submit:124–129`) and execute against that immutable snapshot even when `vN+1` is published.
- **Organization-Aware Routing vs. Org Dependencies (`[TARGET]`):** `WorkflowPhase` routing (`targetDepartmentId`, `WorkflowCondition`) remains independent of `DepartmentRelationship` (organizational dependency metadata). Flat orgs (`OD-1`) route tasks using `ORGANIZATION`, `TEAM`, or `ASSIGNED_ONLY` when `targetDepartmentId` is `NULL`.
- **Targeted Implementation Fixes (`[TARGET]`):**
  1. **Authorization:** Enforce `ORG_ADMIN` / `DEPT_MANAGER` (own dept) / `WORKFLOW_MANAGE` in `WorkflowDefinitionController` & `WorkflowDefinitionService` (`editDraft`, `validateAndPublish`, `archive`), and route `WorkflowRuntimeService` checks through `AuthorizationScopeEvaluator`.
  2. **`PARALLEL_SPLIT` SLA Initialization:** Fix `WorkflowRuntimeService.enterPhase` (`L686–688`) so tasks spawned inside `PARALLEL_SPLIT` invoke `slaService.startTaskSla(...)` identically to sequential `HUMAN_TASK`/`APPROVAL` nodes.
  3. **Scheduled SLA Evaluation:** Wire `SlaService.evaluateSlaAt` to the durable background scheduler so reminders and breaches fire automatically without manual `POST /api/sla/evaluate`.

```mermaid
flowchart LR
  WD["WorkflowDefinition + WorkflowVersion [EXISTING]"] -->|Pinned on Submit| WI["WorkflowInstance (workflowVersionId) [EXISTING]"]
  WI --> PH{"WorkflowPhase [EXISTING]"}
  PH -->|Sequential Task/Approval| T1["WorkflowTask + startTaskSla [EXISTING]"]
  PH -->|PARALLEL_SPLIT| T2["Parallel Tasks + startTaskSla [TARGET FIX]"]
  T1 --> ASE["AuthorizationScopeEvaluator [TARGET]"]
  T2 --> ASE
  ASE -->|Claim / Approve / Reassign| AUD["AuditEvent + History [EXISTING]"]
  SLA["Scheduled SlaService [TARGET]"] -.->|Evaluate| T1
  SLA -.->|Evaluate| T2
```

---

## Section 14 — Deployment Architecture

### Mandatory V1 vs. Later Maturity
- **Mandatory V1 Components:** React 18 static bundle (served via reverse proxy/CDN), `flownexus-api` container (Java 21), PostgreSQL 16 (with persistent volume + automated `pg_dump -Fc`), SMTP relay (Brevo), Object Storage (S3/MinIO) + Malware Scanner (ClamAV/API) for `M3`, LLM API access for `M4`.
- **Optional / Post-V1 Components:** Separate `flownexus-worker` container (can start as in-process worker profile in single-instance V1), Redis (required **only** when scaling `flownexus-api` beyond 1 replica so `LoginRateLimiter` is shared).
- **Environments:**
  - **Local Dev:** `docker-compose.yml` (`postgres:16-alpine` + optional MinIO/ClamAV), `Logging*EmailSender` (`dev` profile), local `RuleBasedBlueprintAnalyzer`.
  - **Test:** H2 unit/slice tests + **real PostgreSQL 16** migration/FK integration tests (`PostgresV*VerificationTest`).
  - **Production:** TLS-terminating Reverse Proxy configuring trusted `X-Forwarded-For` (`server.forward-headers-strategy`), containerized `flownexus-api` (+ `flownexus-worker` with separate liveness/readiness probes), managed PostgreSQL 16, Flyway run once pre-traffic/on startup lock, secrets injected via environment/secrets manager (never default dev JWT secret), and periodic encrypted `pg_dump -Fc` backups verified via **actual restore drills into an isolated PostgreSQL environment** (`pg_restore -l` alone is insufficient).

```mermaid
flowchart TB
  USR["Users / Admins"] -->|HTTPS| RP["Reverse Proxy (TLS + Trusted X-Forwarded-For) [TARGET]"]
  RP --> WEB["React 18 Static Assets"]
  RP --> API["flownexus-api Container (Java 21) + /actuator/health & metrics"]
  API -->|JDBC| PG["PostgreSQL 16 (Primary + Automated Backups)"]
  API -->|Optional Multi-Instance Only| RED["Redis (Distributed Rate Limiter)"]
  API --> S3["Object Storage (S3/MinIO)"]
  API --> SMTP["Brevo SMTP"]
  WRK["flownexus-worker (Profile or Separate Container)"] --> PG
  WRK --> S3
  WRK --> AV["Malware Scanner"]
  WRK --> LLM["External AI Provider"]
```

---

## Section 15 — Observability and Operational Architecture

| Capability | Minimum V1 Requirement (`[TARGET]`) | Later Maturity |
|---|---|---|
| **Structured Logging & Correlation** | JSON logs with `MDC` `correlationId` (`CorrelationIdFilter` `[EXISTING]`), `tenantId`, `actorId` | Centralized log aggregation & SIEM |
| **Tenant-Aware Audit** | Append-only `audit_events` (`[EXISTING]`) extended for Discovery, Scan, Role Diff, and `AD-11` exceptions | Tamper-evident external archival |
| **Health & Readiness Checks (Correction 11)** | Separate `/actuator/health/liveness` (process alive; does **not** restart-loop on transient DB outage) and `/actuator/health/readiness` (fails when PostgreSQL is unavailable), plus independent worker heartbeat/health monitoring | OpenTelemetry distributed tracing |
| **Minimum V1 Metrics** | API latency & error rates, DB connectivity/pool, job queue depth, job retries & lease expiry, scanner failures (`SCAN_FAILED`) & rejections (`REJECTED`), AI provider latency & fallback rate, token/cost usage, and authorization denials (`403`) | Automated PagerDuty/Slack alerting |
| **Security Monitoring** | Alertable events for `TOKEN_REUSE_DETECTED`, repeated `403` denials, scanner rejections, and failed allowlist validations | Automated anomaly throttling |

---

## Section 16 — Non-Functional Requirements

| Category | Target Requirement | Status |
|---|---|---|
| **Security & Tenant Isolation** | Zero cross-tenant data leakage; cross-tenant probes return `404`; deny-by-default `403` on missing scopes; DB composite FKs reject cross-tenant links | Mandatory Baseline |
| **Availability** | API uptime target (e.g., 99.5%–99.9%) & RPO/RTO targets | `PROPOSED — REQUIRES PRODUCT OWNER APPROVAL` |
| **Performance** | P95 interactive API latency (e.g., `< 300ms`); async AI/scan jobs offloaded from HTTP threads (`202 Accepted`) | `PROPOSED — REQUIRES PRODUCT OWNER APPROVAL` |
| **Scalability** | Stateless API horizontal scaling once `LoginRateLimiter` is externalized; `FOR UPDATE SKIP LOCKED` multi-worker scaling | Architectural Baseline |
| **Reliability & Backup** | Daily encrypted `pg_dump -Fc` backups + **periodic restore drills into an isolated PostgreSQL environment** (not `pg_restore -l` alone); RPO/RTO targets `PROPOSED — REQUIRES PRODUCT OWNER APPROVAL` | Mandatory Baseline (`RPO/RTO` PO Approval) |
| **Maintainability** | ArchUnit acyclic module enforcement + real PostgreSQL 16 migration tests in CI | Mandatory Baseline |
| **Auditability & Retention** | Immutable `audit_events`; configurable retention/purge for `discovery_documents` & extracted text | `PROPOSED — REQUIRES PRODUCT OWNER APPROVAL` (retention period) |
| **Privacy & AI Cost Control** | Per-tenant AI token/job quotas, prompt-size caps, PII minimization, and no training on tenant documents | `PROPOSED — REQUIRES PRODUCT OWNER APPROVAL` (quota limits) |

---

## Section 17 — Failure Modes and Recovery

| Failure Mode | Fail-Safe Behavior | Recovery Strategy |
|---|---|---|
| **Database unavailable** | API fails health check (`503`); no partial state committed | Restore PostgreSQL / failover; workers resume `PENDING` jobs & expired leases |
| **Email provider unavailable** | Registration/invite/notification DB write succeeds; `OutboxEvent` stays `PENDING` | Outbox poller retries with exponential backoff; admin can re-trigger |
| **AI provider timeout** | HTTP thread unaffected; job retries up to `max_attempts` | Fallback to `RuleBasedBlueprintAnalyzer` (`RULE_BASED_FALLBACK`) |
| **AI invalid response / bad permissions** | Fail proposal validation **closed**; never persist partial/privileged roles | Record sanitized `failure_reason`; retry or route to `RULE_BASED_FALLBACK` / manual setup |
| **Malware scanner unavailable** | Document stays `QUARANTINED` -> `SCAN_RETRY_PENDING` -> `SCAN_FAILED`; **never `CLEAN`** | Extraction blocked; admin sees `SCAN_FAILED` and triggers re-scan or re-upload once scanner recovers |
| **Object storage unavailable** | Upload/download fails safely (`503`); no orphan DB `CLEAN` state | Retry upload/scan; reconcile orphan quarantine keys via retention sweeper |
| **Worker crash / Expired lease** | `PROCESSING` job lease expires after `heartbeat_at + lease_timeout` | Healthy worker reclaims job via sweeper if `attempt_count < max_attempts` |
| **Duplicate job execution** | `UNIQUE (tenant_id, idempotency_key)` + active-session constraint blocks duplicate | Return existing active/completed job ID (`200`/`409`) |
| **Failed configuration publication** | Single `@Transactional` boundary rolls back materialization; `vN` remains active | Fix validation/conflict and re-submit approval |
| **Token revocation** | `tokenVersion` bump + `refresh_tokens` revocation rejects active JWTs immediately (`401`) | User re-authenticates with updated roles/scopes |
| **Partial workflow execution** | ACID transaction per task transition; `WorkflowInstance` remains pinned to `workflowVersionId` | Idempotency key (`uq_wf_inst_idemp`) prevents duplicate submissions |

---

## Section 18 — Security Threat Model

| Threat | Attack Surface | Potential Impact | Preventive Control | Detection Mechanism | Recovery Strategy |
|---|---|---|---|---|---|
| **Cross-tenant access** | ID tampering in URL/body | Tenant data leak | `TenantContext` + `AuthorizationScopeEvaluator` + DB composite FKs | `404` logs + cross-tenant integration tests | Revoke compromised session; audit scope |
| **Privilege escalation** | `WorkflowDefinitionController`, `RbacService`, `Designation` | Unauthorized workflow/role changes | Fix `M0` auth gaps; `RbacService` allowlists; separate `Designation` from `Role` | `AuditEvent` (`ROLE_PERMISSIONS_UPDATED`, `403`) | Bump `tokenVersion`; revert role permissions |
| **Broken object-level auth (BOLA)** | Dept/Task/Document endpoints | Cross-dept data mutation | `AuthorizationScopeEvaluator` on every service resource call; `NULL` dept denial | `ACCESS_DENIED` audit events | Patch missing evaluator call; audit affected records |
| **JWT misuse / stale claims** | Replayed or pre-revocation JWT | Post-demotion access | `tokenVersion` DB check per request + bump on role/scope change | `401` on `tv` mismatch | Force re-login; revoke refresh family |
| **Refresh-token reuse** | Stolen `fn_refresh` cookie/token | Session hijacking | SHA-256 hash + strict rotation + family-wide revocation | `TOKEN_REUSE_DETECTED` audit event | Entire token family revoked immediately |
| **Invitation abuse** | `/api/invitations/accept` | Suspended-org join / wrong dept | Verify `Organization::isActive`, 5-case dept/team matrix, `CORE == APPROVED` gate | Invitation audit trail | Deactivate user; revoke tokens |
| **Malicious document upload** | Discovery doc upload | Malware spread / stored XSS | Size cap, magic-byte check, quarantine prefix, AV scan before `CLEAN` | `REJECTED` / `SCAN_FAILED` audit events | Purge infected object; alert admin |
| **Parser exploitation** | PDF/DOCX/XLSX extraction | DoS / Zip-bomb / OOM | Sandboxed in-memory parser with page/char/ratio caps on `CLEAN` immutable object only | Worker timeout / OOM metrics | Quarantine/reject malformed doc |
| **Prompt injection** | Uploaded policy docs / free text | Manipulated blueprint | Untrusted-input model, zero AI write tools, strict JSON schema | Schema/allowlist validation failure logs | Discard AI output; use `RULE_BASED_FALLBACK` |
| **AI permission escalation** | AI-proposed custom roles | `ROLE_PLATFORM_*` or admin grant | Fail-closed `PermissionRepository` allowlist + human diff review (`OD-2`) | Allowlist rejection audit event | Reject proposal; manual admin role review |
| **Worker / job tampering** | Job payload / race conditions | Double execution / spoofed tenant | `FOR UPDATE SKIP LOCKED`, server-derived `tenant_id`, immutable `object_version_id` | Lease-timeout & duplicate-key alerts | Cancel/reclaim job; audit |
| **Trusted proxy spoofing** | Spoofed `X-Forwarded-For` | Rate-limit bypass | Strip/ignore `X-Forwarded-For` unless from trusted reverse proxy CIDR | Rate-limit anomaly logs | Block offending edge IP |

---

## Section 19 — Architecture Decision Records (`HLD-01` – `HLD-10`)

> All HLD, AD, and OD decisions below remain **`PROPOSED — PENDING PRODUCT OWNER APPROVAL`**.

### `OD` / `AD` → `HLD` → `LLD` → Delivery Phase Traceability Matrix (Section 19)

| Source Decision | Meaning (Preserved) | HLD Decision | LLD Document | Delivery Phase | Notes / Status |
|---|---|---|---|---|---|
| `OD-1` / `AD-02` | Flat / departmentless organizations (nullable FKs, no fake `"General"`/`"Default"` units) | `HLD-03` (DB impact in `HLD-01`) | `LLD-02`, `LLD-03` | `M1` | `PROPOSED — PENDING PO APPROVAL` |
| `OD-2` / `AD-08` | Single designated Org Admin Core approval & publication after mandatory review | `HLD-09` | `LLD-05` | `M2`, `M5` | `PROPOSED — PENDING PO APPROVAL` |
| `AD-05` | Discovery lifecycle (`CORE` vs. `OPERATIONAL` tracks) & immutable versioning | `HLD-09` | `LLD-05` | `M2`, `M5` | Distinct from `OD-2` approval authority; `PROPOSED — PENDING PO APPROVAL` |
| `OD-3` | Async AI analysis + deterministic `RULE_BASED_FALLBACK` | `HLD-05`, `HLD-07` | `LLD-07`, `LLD-08` | `M3` (jobs), `M4` (AI) | `PROPOSED — PENDING PO APPROVAL` |
| `AD-07` | AI proposal-only architecture & fail-closed validation | `HLD-07` | `LLD-08` | `M4` | `PROPOSED — PENDING PO APPROVAL` |
| `OD-4` / `AD-11` | Single primary dept/team membership in V1 + `UNSUPPORTED_IN_V1` & PO exception governance | `HLD-03` | `LLD-02`, `LLD-05` | `M1`, `M5` | `PROPOSED — PENDING PO APPROVAL` |
| `OD-5` / `AD-09` | `LEGACY_GRANDFATHERED` compatibility for pre-existing `ACTIVE` organizations | `HLD-09` | `LLD-05` | `M2`, `M5` | `PROPOSED — PENDING PO APPROVAL` |
| `OD-6` / `AD-10` | Role-permission change diff & immediate `tokenVersion` / refresh-token invalidation | `HLD-04` | `LLD-01`, `LLD-05` | `M0`, `M5` | `PROPOSED — PENDING PO APPROVAL` |
| `AD-01` | Centralized `AuthorizationScopeEvaluator` | `HLD-04` | `LLD-01` | `M0`, `M1` | `PROPOSED — PENDING PO APPROVAL` |
| `AD-03` | Configurable industry-independent organization model (`BU`, `Branch`, `Location`, `DepartmentRelationship`) | `HLD-03` | `LLD-02` | `M1`, `M5` | `PROPOSED — PENDING PO APPROVAL` |
| `AD-04` | Separation of `Designation` / `EmployeeCategory` from RBAC `Role` | `HLD-03` | `LLD-02` | `M1`, `M5` | `PROPOSED — PENDING PO APPROVAL` |
| `AD-06` | Secure document ingestion (quarantine, 6-state scanner, hash/version binding, safe extraction) | `HLD-06` | `LLD-06` | `M3` | `PROPOSED — PENDING PO APPROVAL` |

*(Conflict Note: Report 14 confirmed `AD-01` and `AD-10` require immediate `M0` fixes because `TenantUserRole.departmentId` is currently unused and `RbacService.assignRoleToUser` does not bump `tokenVersion`—resolved in `HLD-04`.)*

| ID | Decision Statement | Current Evidence | Proposed Target | Alternatives Considered | Pros / Cons | Security & Ops Implications | Dependencies | Approval Status |
|---|---|---|---|---|---|---|---|---|
| **HLD-01** | Shared PostgreSQL 16 DB & shared schema with composite tenant FKs | `V1`–`V13` use `tenant_id` with single-column FKs | Add `UNIQUE (tenant_id, id)` + composite FKs | DB-per-tenant; schema-per-tenant | **Pro:** Simple ops, ACID joins. **Con:** Requires strict composite FK discipline. | Prevents DB-level cross-tenant FK links; standard backup/restore | PostgreSQL 16, Flyway | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-02** | Modular Monolith with acyclic ArchUnit boundaries | 11 modules + `ModuleBoundaryTest`; `platform`↔`identity` cycle | Break cycle via ports/DTOs; add ArchUnit cycle check | Microservices | **Pro:** Transactional consistency, low ops. **Con:** Shared runtime blast radius. | Enforces module encapsulation; simple single-JAR CI/CD | `ArchUnit`, `sharedkernel` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-03** | Configurable org model with V1 single-primary dept/team & PO exception governance (`AD-11`) | `TenantUser` nullable dept/team (`V1:38–39`); `V2` `NOT NULL` | Nullable `V2` FKs, 5-case matrix, `M1` org entities, `UNSUPPORTED_IN_V1` gate | Full M:N `tenant_user_memberships` in V1 | **Pro:** Protects Phase 4–7 stability & flat orgs. **Con:** Multi-unit employee membership deferred. | Prevents invalid dept/team links; requires PO exception governance | `OD-1`, `OD-4`, `AD-02`–`04`, `AD-11` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-04** | Centralized `AuthorizationScopeEvaluator` (in `identity` via `sharedkernel` contract) + typed `tenant_user_role_scopes` | Global union (`AuthService:416–449`); `departmentId` unused; 3 auth gaps | `Tenant + Permission + Role Scope + Resource` + `tokenVersion` bump on role/scope change | Keep ad-hoc `primaryDepartmentId` checks | **Pro:** Eliminates cross-dept leaks & BOLA. **Con:** Refactoring service entry points. | Deny-by-default; `NULL` scope never grants org-wide access | `OD-6`, `AD-01`, `AD-10` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-05** | Database-backed durable async jobs (`FOR UPDATE SKIP LOCKED`) & outbox/SLA pollers | No async/scheduled workers identified in Report 14 scope; manual `OutboxEvent` & `SlaService` | `document_scan_jobs` (`M3`) + `blueprint_analysis_jobs` (`M4`) + lease/heartbeat/backoff | Kafka / RabbitMQ / Redis Streams | **Pro:** Zero broker ops, transactional. **Con:** Polling overhead at extreme scale. | Idempotent, restart-recoverable, tenant-isolated job claiming | PostgreSQL 16, `notifications`, `sla` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-06** | Object storage with quarantine, immutable version/hash & 6-state scanner | Metadata-only `AttachmentService` (`V6`); manual `ScanStatus` | `DocumentStorageAdapter`, SHA-256 + object version, `QUARANTINED`, `SCANNING`, `SCAN_RETRY_PENDING`, `SCAN_FAILED`, `REJECTED`, `CLEAN` | Local disk storage; DB `BYTEA` blobs | **Pro:** Scalable, malware/tamper-safe. **Con:** Adds S3/MinIO & AV dependencies. | Fail-closed on scanner outage (`SCAN_FAILED`); extraction bound to scanned version | S3/MinIO, AV, `AD-06` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-07** | Provider-agnostic `BlueprintAnalyzer` SPI with fail-closed validation | No AI clients or deps identified in Report 14 scope | `BlueprintAnalyzer` + `RULE_BASED_FALLBACK` + strict JSON/allowlist check | Direct vendor SDK coupling; auto-apply AI | **Pro:** Vendor-neutral, offline-testable. **Con:** Fallback is simpler than LLM. | Untrusted-input isolation; unknown/platform perms fail validation closed | `HLD-05`, `OD-3`, `AD-07` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-08** | Separate `WorkflowDefinition`/`Version` and pinned `WorkflowRuntime` | Implemented (`V3`–`V5`); `submit` pins `workflowVersionId` | Keep separation; fix definition auth & `PARALLEL_SPLIT` SLA | Unpinned dynamic workflow execution | **Pro:** In-flight instances stay stable. **Con:** Minor `M0`/`M1` fixes needed. | Closes `WorkflowDefinitionController` auth gap; ensures SLA coverage | `workflowdefinition`, `workflowruntime`, `sla` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-09** | Human-approved Core/Operational Discovery lifecycle (`OD-2`, `OD-5`) | Not implemented | Guided Wizard, provenance separation, single Org Admin Core gate, `LEGACY_GRANDFATHERED` | Platform Super Admin approval; auto-publish | **Pro:** Zero onboarding deadlock, human control. **Con:** Blocks new org invites until Core approved. | Mandatory clarification/conflict resolution & role diff audit | `OD-2`, `OD-5`, `AD-05`, `AD-08`, `AD-09` | `PROPOSED — PENDING PO APPROVAL` |
| **HLD-10** | Containerized API + independently deployable worker profile & Actuator | Postgres-only `docker-compose.yml`; in-memory rate limiter; no metrics | API + worker containers/profiles, Actuator/Micrometer, trusted proxy, optional Redis | Monolithic single container forever | **Pro:** Smooth scaling path. **Con:** Requires CI/CD & secret management setup. | Protects rate limiter from IP spoofing; exposes operational health/metrics | `HLD-05`, `HLD-06` | `PROPOSED — PENDING PO APPROVAL` |

---

## Section 20 — Phased Architecture Delivery Plan (`M0`–`M5`)

| Phase | Objectives | Dependencies | Modules Affected | DB Impact | API & Frontend Impact | Security & Testing Requirements | Exit Criteria |
|---|---|---|---|---|---|---|---|
| **M0: Security Foundation** | Concrete `AuthorizationScopeEvaluator` (in `identity`), role-permission binding, scope enforcement, `tokenVersion` bump on role/scope change, auth & `InvitationService` fixes, break `platform`↔`identity` cycle, workflow definition auth | Approved `HLD-02`, `HLD-04` | `sharedkernel`, `identity`, `organization`, `workflowdefinition`, `workflowruntime`, `platform` | `tenant_user_role_scopes` (typed nullable FK table; `M0` `ORG`/`DEPT`/`ASSIGNED_ONLY`) | Dynamic `GET /api/rbac/roles` in `OrgAdminDashboard.tsx`; `403`/`401` handling | Cross-dept `403`, `NULL`-dept manager denial, immediate JWT invalidation, ArchUnit cycle test | Existing 60+ H2 tests + new security & ArchUnit tests pass |
| **M1: Organization Model & Tenant Integrity** | Flat-org nullable FKs (`OD-1`), 5-case membership validation, composite tenant FKs (`UNIQUE (tenant_id, id)`), `business_units`, `branches`, `locations`, `designations`, `employee_categories`, `department_relationships`, extend scopes to `TEAM`/`BU`/`BRANCH`/`LOCATION` | `M0`, approved `HLD-01`, `HLD-03` | `organization`, `identity`, `workflowruntime` | Additive Flyway migration (`locations` composite FKs, nullable `V2` FKs, typed scope FKs) | New org-unit APIs + flat-org invite UI (no `@NotNull teamId`) | All 5 membership combos, cross-tenant composite FK rejection, cycle detection | Real PostgreSQL 16 migration & composite FK tests pass |
| **M2: Discovery Lifecycle & Configuration Versioning** | `organizationdiscovery` module, Wizard Draft APIs, provenance separation, `CORE`/`OPERATIONAL` tracks, `LEGACY_GRANDFATHERED` backfill (`OD-5`), configuration versioning, review & approval workflow | `M1`, approved `HLD-09` | `organizationdiscovery`, `organization`, `platform`, `audit` | `discovery_sessions`, `discovery_answers`, `configuration_versions` | Discovery Wizard UI + status APIs | Backfill only `ACTIVE` legacy orgs; tenant-only access (`404` cross-tenant) | Legacy backfill & state-transition PostgreSQL tests pass |
| **M3: Durable Job Foundation & Secure Document Ingestion** | Durable job tables & `FOR UPDATE SKIP LOCKED` claim mechanism, worker execution, lease/heartbeat recovery, retry/backoff & audit, `DocumentStorageAdapter`, quarantine, 6-state malware scanner, immutable object/hash binding, safe extraction | `M2`, approved `HLD-05`, `HLD-06` | `organizationdiscovery`, `attachments`, `sharedkernel`, `audit` | `discovery_documents`, `document_scan_jobs` / durable job foundation | Multipart upload + scan-status UI (`SCAN_FAILED` vs `REJECTED`) | Magic-byte/size tests, scanner failure/timeout/retry exhaustion tests, hash-binding & worker lease-recovery tests | Only `CLEAN` immutable objects reach extraction; fail-closed & job recovery verified |
| **M4: AI Blueprint Analysis & Integration** | `BlueprintAnalyzer` SPI, provider adapters, `RULE_BASED_FALLBACK`, strict schema validation, fail-closed permission allowlist, AI cost/usage tracking, outbox & SLA scheduling (`PARALLEL_SPLIT` SLA fix) | `M3`, approved `HLD-07`, `HLD-08` | `organizationdiscovery`, `notifications`, `sla`, `identity` | `blueprint_analysis_jobs`, `architecture_blueprints` | Async analyze/poll/cancel APIs + Blueprint review UI | Prompt-injection/unknown-perm fail-closed test, transient-retry/fallback test, `PARALLEL_SPLIT` SLA test | Allowlist fail-closed, fallback & scheduler tests pass |
| **M5: Configuration Publication & Operational Hardening** | Atomic Core publication & full-entity materialization, 3-category `InvitationService` gate (`409` for unapproved new orgs), `AD-11` PO exception gate, Actuator liveness/readiness & V1 metrics, deployment hardening, isolated PostgreSQL backup/restore drill | `M1`, `M2`, `M4`, approved `HLD-10` | `organizationdiscovery`, `organization`, `identity`, `sharedkernel` | `configuration_exceptions`, `infra/` Dockerfiles | Approval/diff confirmation UI + `409` gate banner | Atomic materialization across all org entities, `vN+1` role diff + `tokenVersion` bump, `AD-11` block/exception tests | End-to-end PostgreSQL 16, restore drill & container smoke suite passes |

---

## Section 21 — LLD Decomposition Plan

| LLD ID | Title | Scope | Dependencies | Expected Diagrams | Key Artifacts (Contracts, Models, Rules, Tests) |
|---|---|---|---|---|---|
| **LLD-01** | Authentication, Identity & Authorization | `AuthorizationScopeEvaluator`, `tenant_user_role_scopes`, `tokenVersion` on role/scope change, trusted proxy IP, auth gap fixes | `HLD-02`, `HLD-04` | Scope evaluation sequence, class diagram | `ScopeEvaluator` SPI, `tenant_user_role_scopes` DDL, `403`/`401` test matrix |
| **LLD-02** | Organization Structure & Membership | Flat-org nullable FKs, 5-case membership matrix, `business_units`, `branches`, `locations`, `designations`, `employee_categories`, `department_relationships` | `LLD-01`, `HLD-03` | ER diagram, relationship cycle check | Org-unit REST DTOs, cycle-detection algorithm, `InvitationService` fixes |
| **LLD-03** | Tenant Data Isolation & DB Integrity | Parent `UNIQUE (tenant_id, id)` keys, composite tenant FKs, domain-specific uniqueness, Flyway forward-only rules | `HLD-01` | Composite FK ER diagram | PostgreSQL 16 DDL patterns, `PostgresV*VerificationTest` specs |
| **LLD-04** | Workflow Authorization & Runtime Improvements | `WorkflowDefinitionService` RBAC, flat-org queue routing, `PARALLEL_SPLIT` `startTaskSla`, scheduled SLA evaluation | `LLD-01`, `HLD-08` | Task/SLA state & routing sequence | Queue query specs, `SlaScheduler`, parallel SLA tests |
| **LLD-05** | Organization Discovery Lifecycle | `discovery_sessions`, `discovery_answers`, `configuration_versions`, provenance enums, `LEGACY_GRANDFATHERED`, `AD-11` exception & `409` invite gate | `LLD-02`, `LLD-03`, `HLD-09` | Core/Op lifecycle & publication sequence | Discovery REST API, transactional materializer, exception schema |
| **LLD-06** | Secure Document Ingestion | `DocumentStorageAdapter`, `MalwareScannerAdapter`, `discovery_documents`, 6-state machine, SHA-256/object-version binding, sandboxed parser | `LLD-05`, `LLD-07`, `HLD-06` | Ingestion & scan state machine | Upload/scan/extract contracts, parser resource-cap rules |
| **LLD-07** | Durable Jobs & Outbox Processing | Durable job tables (`document_scan_jobs`, `blueprint_analysis_jobs`), `FOR UPDATE SKIP LOCKED` poller, lease/heartbeat sweeper, exponential backoff, `OutboxDispatcher` | `HLD-05` | Worker claim/lease sequence | Job state machine, SQL claim queries, crash-recovery tests |
| **LLD-08** | AI Blueprint Analysis | `BlueprintAnalyzer` SPI, LLM adapter, `RuleBasedBlueprintAnalyzer`, prompt builder, strict JSON schema & fail-closed allowlist validator | `LLD-06`, `LLD-07`, `HLD-07` | AI validation pipeline | JSON schema spec, allowlist rejection rules, cost-tracking fields |
| **LLD-09** | Deployment & Observability | Dockerfiles (`api`, `worker`), Actuator liveness/readiness & V1 metrics, structured logging, trusted proxy config, isolated PostgreSQL restore drill runbook | `HLD-10` | Production deployment & metrics flow | `docker-compose` profiles, `/actuator` config, backup/restore drill scripts |

---

## Section 22 — Open Decisions and Product Owner Approval

| Category | Decision ID | Question | Available Options | Recommended Option | Trade-Offs | Consequences of Postponing | Required Approver | Status |
|---|---|---|---|---|---|---|---|---|
| **Product** | `OD-1` / `AD-02` | Confirm flat/departmentless organization rules & nullable `V2` FKs | (A) Nullable FKs + backend org-config validation; (B) Artificial `"General"` units | **Option A** | Clean domain model vs. nullable query handling | Blocks `M1` & flat-org onboarding | Product Owner | `PROPOSED — PENDING PO APPROVAL` |
| **Product** | `OD-2` / `AD-08` | Confirm single Org Admin Core approval without 2nd-admin countersignature | (A) Single Org Admin after mandatory review; (B) Platform Super Admin / 2nd admin | **Option A** | Zero onboarding deadlock vs. single-admin trust | Blocks `M5` approval workflow | Product Owner | `PROPOSED — PENDING PO APPROVAL` |
| **Product** | `OD-4` / `AD-11` | Confirm `UNSUPPORTED_IN_V1` block & PO exception governance (including expiry duration) for mandatory multi-unit membership | (A) Block publication unless time-bound PO exception exists; (B) Build M:N membership in V1 | **Option A** | Protects V1 timeline & runtime stability vs. deferred M:N | Blocks `M2`/`M5` validation rules | Product Owner (+ Security Lead) | `PROPOSED — PENDING PO APPROVAL` |
| **Product** | `OD-5` / `AD-09` | Confirm exact `LEGACY_GRANDFATHERED` backfill predicate (`ACTIVE` orgs with depts/users) | (A) Backfill `ACTIVE` legacy orgs; (B) Force all existing orgs through Wizard | **Option A** | Zero legacy disruption vs. legacy orgs skip Discovery | Blocks `M2` migration | Product Owner | `PROPOSED — PENDING PO APPROVAL` |
| **Security** | `SEC-01` | Should `AuthService.loginTenant` require `emailVerified == true` for non-admin users? `[NOT VERIFIED]` | (A) Enforce `emailVerified == true`; (B) Allow login with warning banner | **Option A** (with verified activation/invite) | Stronger account security vs. friction if SMTP fails | Leaves unverified login behavior ambiguous in `LLD-01` | Product Owner / Security Lead | `PROPOSED — PENDING PO APPROVAL` |
| **Security** | `OD-6` / `AD-10` | Confirm immediate `tokenVersion` revocation & role-permission diff confirmation UX | (A) Immediate bump + diff UI; (B) Wait for 30m JWT expiry | **Option A** | Immediate revocation vs. user re-login on role edit | Blocks `M0` RBAC hardening | Product Owner / Security Lead | `PROPOSED — PENDING PO APPROVAL` |
| **Architecture** | `HLD-01`–`HLD-10` | Approve Target HLD decisions `HLD-01` through `HLD-10` | Approve / Modify per Section 19 | **Approve with `M0`–`M5` sequence** | Phased risk reduction vs. upfront `M0` security work | Blocks all LLD work (`LLD-01`–`LLD-09`) | Product Owner / Architecture Lead | `PROPOSED — PENDING PO APPROVAL` |
| **Infrastructure** | `INF-01` | Select V1 Object Storage (`S3` vs `MinIO`) & Malware Scanner (`ClamAV` vs managed API) | (A) S3/MinIO + ClamAV; (B) Managed cloud AV + S3 | **Option A (local MinIO/ClamAV, prod S3/ClamAV)** | Self-contained vs. container memory footprint | Blocks `LLD-06` (`M3`) | Architecture / Ops Lead | `PROPOSED — PENDING PO APPROVAL` |
| **Infrastructure** | `INF-02` | Select primary LLM provider & per-tenant AI cost/token quotas (`OD-3`) | OpenAI / Gemini / Anthropic + quotas | **Provider-agnostic SPI + PO-approved quotas** | Cost predictability vs. vendor feature differences | Blocks `LLD-08` (`M4`) | Product Owner / Tech Lead | `PROPOSED — PENDING PO APPROVAL` |
| **Operational** | `OPS-01` | Approve V1 deployment topology (in-process vs separate worker container) & NFR targets (availability, P95 latency, retention) | (A) Single API+worker JAR in V1, split in prod; (B) Separate worker from day 1 | **Option A** | Simpler V1 ops vs. shared API/worker CPU | Blocks `LLD-09` & Section 16 NFR sign-off | Product Owner / Ops Lead | `PROPOSED — PENDING PO APPROVAL` |
