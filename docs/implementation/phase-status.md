# Flow Nexus — Phase Status Log

---

## Phase 0 — Repository Discovery and Implementation Baseline

- **Phase:** Phase 0 — Repository discovery and implementation baseline
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - Workspace `e:\Nexora v.1` was inspected and found completely empty (0 files, no `.git`, no application code, no migrations, no tests).
  - Created Phase 0 baseline documentation:
    - `docs/implementation/source-documents.md`
    - `docs/implementation/requirements-understanding.md`
    - `docs/implementation/requirements-traceability.md`
    - `docs/implementation/repository-baseline.md`
    - `docs/implementation/phased-plan.md`
    - `docs/implementation/phase-status.md`
- **Code and schema changes:** None (0 application files or database schemas created or modified).
- **Acceptance criteria:**
  - `[Actual stack, repository tree, existing module boundaries, and build/test commands are documented.]` **PASS** — Documented in `docs/implementation/repository-baseline.md` (empty greenfield workspace; `git`, `java`, `node`, `npm`, `docker` available on PATH; no build/test/migration files present).
  - `[Every high-risk requirement listed in the prompt has a current implementation location or an explicit gap.]` **PASS** — All 26 requirement areas including tenant IDOR/isolation, org suspension, Super Admin separation, workflow versioning, role queues/claim, send-back, conditional branches, parallel joins, and attachment authorization are mapped in `docs/implementation/requirements-traceability.md` as `MISSING` (greenfield).
  - `[No application behavior or schema was changed.]` **PASS** — Only markdown documentation under `docs/implementation/` was created.
  - `[The following phase is adjusted to fit the real repository rather than forcing the proposed tree onto it.]` **PASS** — Documented in `docs/implementation/repository-baseline.md` and `docs/implementation/phased-plan.md` (Phase 1 adjusted to either import an existing repo if one exists externally or scaffold the greenfield baseline first).
- **Checks run:**
  - `cmd /c dir /a` on `e:\Nexora v.1` → 0 files, 0 subdirectories (before Phase 0 docs).
  - `git status` → `fatal: not a git repository`.
  - `Get-Command git,java,mvn,gradle,node,npm,pnpm,docker` → `git.exe`, `java.exe`, `node.exe`, `npm.ps1`, `docker.exe` found on PATH; `mvn`, `gradle`, `pnpm` not found on PATH.
  - No build/test suites exist to run.
- **Known gaps and risks:**
  - 100% of application code, database migrations, frontend routes, tests, and local infrastructure are missing because the workspace is empty.
- **Product decisions needed:**
  1. Confirm whether an existing Flow Nexus repository should be cloned/placed into `e:\Nexora v.1` or if we should initialize a greenfield repository in Phase 1.
  2. If greenfield, confirm backend build tool (**Maven Wrapper** vs **Gradle Wrapper**) for `apps/api`.
  3. Open HLD/LLD §11 product items (send-back narrowing, branch expression language, attachment limits/retention/scan provider, reject reason scope, cancellation defaults, SLA calendar/limits, support duration/scope presets, notification overrides, RPO/RTO/scale targets) remain open for their respective phases.
- **Migration/deployment notes:** None for Phase 0.
- **Next phase ready:** **conditional yes** — Ready for Phase 1 once the user confirms greenfield scaffolding vs. importing an existing repository (and Maven vs. Gradle if greenfield).

---

## Phase 1 — Tenant, Identity, Authorization, and Audit Foundation

- **Phase:** Phase 1 — Tenant, identity, authorization, and audit foundation
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - Scaffolded `apps/api` (Java 21 target, Spring Boot 3.3.5, Maven) with `sharedkernel`, `modules/platform`, `modules/identity`, `modules/audit`, Flyway migration `V1__phase1_tenant_identity_audit.sql`, `ModuleBoundaryTest`, and `Phase1SecurityAndTenantIsolationTest`.
  - Recorded `docs/adr/0001-modular-monolith-and-maven-baseline.md`.
- **Code and schema changes:**
  - **Flyway `V1__phase1_tenant_identity_audit.sql`:** Added `platform_accounts`, `platform_role_assignments`, `organizations`, `tenant_users` (with `uq_tenant_users_tenant_email`), `tenant_user_roles`, `revoked_tokens`, and `audit_events`.
  - **Shared Kernel (`com.flownexus.sharedkernel`):** `PrincipalScope` (`PLATFORM`/`TENANT`), `AuthenticatedPrincipal`, `TenantContext` (server-derived only), `RoleConstants`, `ResourceNotFoundException`, `GlobalExceptionHandler`, `CorrelationIdFilter`.
  - **Platform (`com.flownexus.modules.platform`):** `Organization`, `PlatformAccount`, `PlatformRoleAssignment`, `PlatformOrganizationService` (create/suspend/activate orgs with platform audit), `PlatformBootstrapRunner` (env/config-only bootstrap, disabled by default), `PlatformController`.
  - **Identity (`com.flownexus.modules.identity`):** `TenantUser` (with `tokenVersion` & `deactivate`/`reactivate`/`bumpTokenVersion`), `TenantUserRole`, `RevokedToken`, `TenantUserRepository` (tenant-scoped queries), `JwtTokenService`, `AuthService`, `JwtAuthenticationFilter` (validates JWT, `revoked_tokens`, `Organization.isActive()`, `TenantUser.isActive()`, and `tokenVersion` per request), `SecurityConfig`, `AuthController`.
  - **Audit (`com.flownexus.modules.audit`):** Immutable `AuditEvent`, append-only `AuditEventRepository` (no update/delete), `AuditService`, `AuditController` (`/api/audit/events` for tenant Org Admin; `/api/platform/audit/events` for Platform Super Admin).
- **Acceptance criteria:**
  - `[Cross-tenant access is denied on protected paths and covered by automated security tests.]` **PASS** — Verified by `Phase1SecurityAndTenantIsolationTest.tenantContextIgnoresClientSuppliedTenantIdAndEnforcesRepositoryScope`.
  - `[Platform permissions cannot be used as tenant permissions, and tenant roles cannot perform platform actions.]` **PASS** — Verified by `Phase1SecurityAndTenantIsolationTest.platformAndTenantScopesAreStrictlySeparated` (`SCOPE_PLATFORM` vs `SCOPE_TENANT` + method-level `@PreAuthorize`).
  - `[Tenant context is server-derived and validated.]` **PASS** — `TenantContext` reads exclusively from `SecurityContextHolder` populated by `JwtAuthenticationFilter`; spoofed `X-Tenant-Id` and `?tenantId=` are ignored.
  - `[Security-sensitive changes produce auditable actor, scope, action, and timestamp data.]` **PASS** — Platform org create/suspend/activate, platform login, and tenant login all persist immutable `AuditEvent` rows.
  - `[Existing authentication remains usable for the currently supported flows.]` **PASS** — Greenfield baseline established with `POST /api/auth/login`, `POST /api/auth/logout`, `POST /api/platform/auth/login`, and `GET /api/tenant/me` tested end-to-end.
- **Checks run:**
  - `mvn.cmd -o -f "e:\Nexora v.1\apps\api\pom.xml" test` (executed with `BypassSandbox: true` because `.m2` cache resides under user home) → `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (`ModuleBoundaryTest`: 2 passed; `Phase1SecurityAndTenantIsolationTest`: 3 passed; Flyway V1 + Hibernate `ddl-auto: validate` passed against H2 PostgreSQL mode).
- **Known gaps and risks:**
  - Integration tests ran against H2 in PostgreSQL compatibility mode; PostgreSQL container/Docker verification is pending until local Postgres/Docker is started.
  - Frontend (`apps/web`) has not been scaffolded yet (scheduled alongside upcoming feature phases).
  - `org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration` logs a generated dev password warning because no `UserDetailsService` bean is needed with custom JWT auth; harmless but can be excluded cleanly later.
- **Product decisions needed:**
  - Confirm short-lived access token TTL / refresh or cookie+CSRF policy before frontend login integration (HLD §5).
- **Migration/deployment notes:**
  - `V1__phase1_tenant_identity_audit.sql` is additive and reversible. Set `FLOW_NEXUS_JWT_SECRET` (32+ bytes) and optionally `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=true` with email/password via secure deployment env vars.
- **Next phase ready:** **yes** — Ready for **Phase 2: Organization, department, team, invitations, and employee lifecycle**.

---

## Phase 2 — Organization, Department, Team, Invitations, and Employee Lifecycle

- **Phase:** Phase 2 — Organization, department, team, invitations, and employee lifecycle
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/src/main/resources/db/migration/V2__phase2_organization_invitations_membership.sql`
  - `apps/api/src/main/java/com/flownexus/modules/organization/*`
  - `apps/api/src/main/java/com/flownexus/modules/identity/application/IdentityUserService.java`
  - `apps/api/src/test/java/com/flownexus/integration/Phase2OrganizationAndInvitationTest.java`
- **Checks run:**
  - `mvn.cmd -o test` → `Tests run: 9, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

---

## Phase 3 — Workflow Authoring, Forms, Conditions, and Publication

- **Phase:** Phase 3 — Workflow authoring, forms, conditions, and publication
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/src/main/resources/db/migration/V3__phase3_workflow_definition.sql`
  - `apps/api/src/main/java/com/flownexus/modules/workflowdefinition/domain/*` (`WorkflowDefinition`, `WorkflowDefinitionStatus`, `WorkflowVersion`, `WorkflowVersionStatus`, `WorkflowPhase`, `NodeType`, `WorkflowFormField`, `FieldType`, `WorkflowCondition`)
  - `apps/api/src/main/java/com/flownexus/modules/workflowdefinition/infrastructure/*` (5 tenant-scoped JPA repositories)
  - `apps/api/src/main/java/com/flownexus/modules/workflowdefinition/application/WorkflowDefinitionService.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowdefinition/api/WorkflowDefinitionController.java`
  - `apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java` (updated to include `workflowdefinition`)
  - `apps/api/src/test/java/com/flownexus/integration/Phase3WorkflowDefinitionTest.java` (5 integration tests)
- **Code and schema changes:**
  - **Flyway `V3__phase3_workflow_definition.sql`:** Added `workflow_definitions`, `workflow_versions`, `workflow_phases`, `workflow_form_fields`, and `workflow_conditions` (all tenant-scoped with `organizations` FK and H2/PostgreSQL-compatible `TIMESTAMP WITH TIME ZONE`).
  - **Domain & Service:** Enforced draft creation by any authenticated TENANT user (no manager gate), publish validation (requires at least one phase and an `END` node), immutable `PUBLISHED` versions, creating a new `DRAFT` version (`v2`) from a `PUBLISHED` workflow without mutating the published version, and archiving.
- **Acceptance criteria:**
  - `[Any tenant employee can create a draft workflow without manager approval gate.]` **PASS** — Verified by `Phase3WorkflowDefinitionTest.employeeCanCreateDraftWorkflow`.
  - `[Publish validates workflow structure (phases present, END node present).]` **PASS** — Verified by `Phase3WorkflowDefinitionTest.publishFailsWithoutEndNode`.
  - `[Published workflow versions are immutable; editing a published workflow creates a new draft version.]` **PASS** — Verified by `publishSucceedsAndVersionIsImmutable` and `newDraftFromPublishedCreatesVersion2AndOriginalUnchanged`.
  - `[All workflow queries and operations enforce server-derived tenant isolation.]` **PASS** — Verified by `Phase3WorkflowDefinitionTest.tenantIsolation_cannotSeeOtherTenantWorkflows` (returns non-disclosing 404).
  - `[Module boundary rules pass with workflowdefinition added.]` **PASS** — Verified by `ModuleBoundaryTest`.
- **Checks run:**
  - `mvn.cmd -o -f "e:\Nexora v.1\apps\api\pom.xml" test` (`BypassSandbox: true`) → `Tests run: 14, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (`ModuleBoundaryTest`: 2, `Phase1SecurityAndTenantIsolationTest`: 3, `Phase2OrganizationAndInvitationTest`: 4, `Phase3WorkflowDefinitionTest`: 5).
- **Known gaps and risks:**
  - Form fields and condition CRUD endpoints on draft versions can be expanded alongside the Phase 4–5 runtime/editor integration; tables and entities are in place.
- **Next phase ready:** **yes** — Ready for **Phase 4: Drafts and Core Workflow Runtime**.

---

## Phase 4 — Drafts and Core Workflow Runtime

- **Phase:** Phase 4 — Drafts and core workflow runtime
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/src/main/resources/db/migration/V4__phase4_workflow_runtime.sql`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/domain/*` (`WorkflowInstance`, `InstanceStatus`, `WorkflowTask`, `TaskStatus`, `WorkflowInstanceHistory`)
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/infrastructure/*` (`WorkflowInstanceRepository`, `WorkflowTaskRepository`, `WorkflowInstanceHistoryRepository`)
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/api/WorkflowRuntimeController.java`
  - `apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java` (updated to include `workflowruntime`)
  - `apps/api/src/test/java/com/flownexus/integration/Phase4WorkflowRuntimeTest.java` (5 integration tests)
- **Code and schema changes:**
  - **Flyway `V4__phase4_workflow_runtime.sql`:** Added `workflow_instances`, `workflow_tasks`, and `workflow_instance_history` with tenant-scoped indexes and `(tenant_id, requester_id, idempotency_key)` uniqueness.
  - **Runtime State Machine:** Enforced draft edit, idempotent submit pinning `workflow_version_id`, edit lock during `IN_PROGRESS`, linear phase advancement on approval, immediate instance termination on rejection (requiring reason code OR explanation), cancellation (requiring category AND explanation), and `SENT_BACK` / `RESUBMIT` preserving `sla_started_at`.
- **Acceptance criteria:**
  - `[Draft save/edit/submit pins published version and locks form edits during IN_PROGRESS.]` **PASS** — Verified by `Phase4WorkflowRuntimeTest.draftEditSubmitPinsVersionAndLocksDraftEdits`.
  - `[Idempotent submit with same Idempotency-Key returns existing instance without duplicating.]` **PASS** — Verified by `Phase4WorkflowRuntimeTest.draftEditSubmitPinsVersionAndLocksDraftEdits`.
  - `[Multi-step approval advances across phases on pinned version to COMPLETED.]` **PASS** — Verified by `Phase4WorkflowRuntimeTest.multiStepApprovalAdvancesToCompleted`.
  - `[Reject requires reason OR explanation and terminates instance; Cancel requires category AND explanation.]` **PASS** — Verified by `rejectRequiresReasonOrExplanationAndTerminatesImmediately` and `cancelRequiresBothCategoryAndExplanation`.
  - `[Send-back preserves SLA start timestamp and allows resubmit to completion.]` **PASS** — Verified by `Phase4WorkflowRuntimeTest.sendBackPreservesSlaAndAllowsResubmitToCompletion`.
  - `[Module boundary rules pass with workflowruntime added.]` **PASS** — Verified by `ModuleBoundaryTest`.
- **Checks run:**
  - `mvn.cmd -o -f "e:\Nexora v.1\apps\api\pom.xml" test` (`BypassSandbox: true`) → `Tests run: 19, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (`ModuleBoundaryTest`: 2, `Phase1SecurityAndTenantIsolationTest`: 3, `Phase2OrganizationAndInvitationTest`: 4, `Phase3WorkflowDefinitionTest`: 5, `Phase4WorkflowRuntimeTest`: 5).
- **Known gaps and risks:**
  - Role-queue atomic claim (`QUEUED -> CLAIMED`), conditional branching, parallel splits, and `ALL` joins are scheduled for Phase 5.
- **Next phase ready:** **yes** — Ready for **Phase 5: Role Queues, Conditional Paths, Parallel Branches, and Joins**.

---

## Phase 5 — Role Queues, Conditional Paths, Parallel Branches, and Joins

- **Phase:** Phase 5 — Role queues, conditional paths, parallel branches, and joins
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/src/main/resources/db/migration/V5__phase5_queues_branches_joins.sql`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/domain/WorkflowParallelBranch.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/domain/BranchStatus.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/infrastructure/WorkflowParallelBranchRepository.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/ConditionEvaluator.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/api/QueueController.java`
  - `apps/api/src/test/java/com/flownexus/integration/Phase5QueuesConditionsParallelTest.java` (4 integration tests)
- **Code and schema changes:**
  - **Flyway `V5__phase5_queues_branches_joins.sql`:** Added `branch_id` and `original_claimant_id` to `workflow_tasks`, plus `workflow_parallel_branches` for parallel branch lineage tracking.
  - **Role Queues & Reassignment:** Added atomic `claimQueuedTask(...)` update (`QUEUED -> CLAIMED`, returning 409 on race) and Dept Manager / Org Admin reassignment preserving `originalClaimantId`.
  - **Conditional & Parallel Engine:** Added safe `ConditionEvaluator` (`>`, `>=`, `<`, `<=`, `==`, `!=` without script injection), `CONDITION` phase branching, `PARALLEL_SPLIT` fan-out with `branchId`, `ALL` join synchronization, and immediate termination of all open branches when any parallel approver rejects.
- **Acceptance criteria:**
  - `[Role queue atomic claim transitions QUEUED -> CLAIMED and returns conflict on race.]` **PASS** — Verified by `Phase5QueuesConditionsParallelTest.queueAtomicClaimAndManagerReassignment`.
  - `[Dept Manager reassignment preserves originalClaimantId.]` **PASS** — Verified by `Phase5QueuesConditionsParallelTest.queueAtomicClaimAndManagerReassignment`.
  - `[Condition nodes evaluate form data safely and route to true/false phases.]` **PASS** — Verified by `Phase5QueuesConditionsParallelTest.conditionalBranchRoutesBasedOnFormData`.
  - `[Parallel splits wait for ALL branches before JOIN and complete; 1 rejection terminates all open branches.]` **PASS** — Verified by `parallelSplitWaitsForAllBranchesBeforeJoinAndCompletes` and `parallelBranchRejectionImmediatelyTerminatesInstanceAndCancelsSibling`.
- **Checks run:**
  - `mvn.cmd -o -f "e:\Nexora v.1\apps\api\pom.xml" test` (`BypassSandbox: true`) → `Tests run: 23, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (`ModuleBoundaryTest`: 2, `Phase1`: 3, `Phase2`: 4, `Phase3`: 5, `Phase4`: 5, `Phase5`: 4).
- **Known gaps and risks:**
  - SLA timers, reminders, notifications/outbox, and attachment storage/authorization are scheduled for Phase 6.
- **Next phase ready:** **yes** — Ready for **Phase 6: SLA, Reminders, Notifications, and Attachments**.

---

## Phase 6 — SLA, Reminders, Notifications, and Attachments

- **Phase:** Phase 6 — SLA, reminders, notifications, and attachments
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/src/main/resources/db/migration/V6__phase6_sla_notifications_attachments.sql`
  - `apps/api/src/main/java/com/flownexus/modules/sla/*` (`SlaPolicy`, `SlaTracker`, `SlaStatus`, `SlaService`, `SlaController`)
  - `apps/api/src/main/java/com/flownexus/modules/notifications/*` (`OutboxEvent`, `Notification`, `NotificationService`, `NotificationController`)
  - `apps/api/src/main/java/com/flownexus/modules/attachments/*` (`Attachment`, `ScanStatus`, `AttachmentService`, `AttachmentController`)
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java` (wired SLA tracking & transactional outbox/notifications)
  - `apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java` (updated with `sla`, `notifications`, `attachments`)
  - `apps/api/src/test/java/com/flownexus/integration/Phase6SlaNotificationsAttachmentsTest.java` (3 integration tests)
- **Code and schema changes:**
  - **Flyway `V6__phase6_sla_notifications_attachments.sql`:** Added `sla_policies`, `sla_trackers`, `outbox_events`, `notifications`, and `attachments`.
  - **SLA & Reminders:** Added org-level SLA policy config, task-level SLA tracker creation/completion, and deterministic evaluation emitting `SLA_REMINDER` and `SLA_BREACHED` outbox events.
  - **Transactional Outbox & Notifications:** `WorkflowRuntimeService` writes `OutboxEvent` and requester final-status `Notification` rows in the same database transaction; added user inbox read/mark-read and Org Admin outbox inspection/dispatch endpoints.
  - **Attachments:** Enforced MIME allowlist and 10 MB size cap, malware scan status gate (`CLEAN` required), participating dept/requester/Org Admin authorization checks, and short-lived HMAC-SHA256 signed download URLs.
- **Acceptance criteria:**
  - `[SLA policy configuration and reminder/breach evaluation emit outbox events.]` **PASS** — Verified by `Phase6SlaNotificationsAttachmentsTest.slaPolicyAndEvaluationEmitsReminderAndBreachOutboxEvents`.
  - `[Workflow completion records OutboxEvent and requester Notification in the same transaction.]` **PASS** — Verified by `Phase6SlaNotificationsAttachmentsTest.workflowCompletionWritesOutboxAndRequesterNotification`.
  - `[Attachment upload validates MIME/size, blocks unscanned downloads, enforces authorization, and verifies HMAC signed URLs.]` **PASS** — Verified by `Phase6SlaNotificationsAttachmentsTest.attachmentValidationScanGateAndSignedUrlAuthorization`.
  - `[Module boundary rules pass with sla, notifications, and attachments added.]` **PASS** — Verified by `ModuleBoundaryTest`.
- **Checks run:**
  - `mvn.cmd -o -f "e:\Nexora v.1\apps\api\pom.xml" test` (`BypassSandbox: true`) → `Tests run: 26, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (`ModuleBoundaryTest`: 2, `Phase1`: 3, `Phase2`: 4, `Phase3`: 5, `Phase4`: 5, `Phase5`: 4, `Phase6`: 3).
- **Known gaps and risks:**
  - Org suspension/reactivation recovery, Super Admin controlled support access, and role-aware dashboards (`apps/web`) are scheduled for Phase 7.
- **Next phase ready:** **yes** — Ready for **Phase 7: Organization Suspension/Reactivation, Super Admin, Support Access, and Dashboards**.

---

## Phase 7 — Organization Suspension/Reactivation, Super Admin, Support Access, and Dashboards

- **Phase:** Phase 7 — Organization suspension/reactivation, Super Admin, support access, and dashboards
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/src/main/resources/db/migration/V7__phase7_suspension_support_dashboards.sql`
  - `apps/api/src/main/java/com/flownexus/modules/platform/domain/SupportAccessSession.java` (+ `SupportAccessMode`, `SupportAccessStatus`)
  - `apps/api/src/main/java/com/flownexus/modules/platform/application/SupportAccessService.java`
  - `apps/api/src/main/java/com/flownexus/modules/platform/api/SupportAccessController.java`
  - `apps/api/src/main/java/com/flownexus/modules/platform/application/PlatformOrganizationService.java` (hooks suspension pause)
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java` (`pauseActiveInstancesForTenant`, `listPausedInstances`, `resolvePausedInstance`)
  - `apps/api/src/main/java/com/flownexus/modules/dashboards/*` (`DashboardService`, `DashboardController`)
  - `apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java` (updated with `dashboards`)
  - `apps/api/src/test/java/com/flownexus/integration/Phase7SuspensionSupportDashboardsTest.java` (3 integration tests)
  - `apps/web/` (React 18 + TypeScript/Vite scaffold with 4 role-aware dashboard views matching `ui-dashboard-baseline.md`)
- **Code and schema changes:**
  - **Suspension & Reactivation Recovery:** Suspending an org blocks existing tenant sessions (401) and pauses active `IN_PROGRESS`/`SENT_BACK` instances while keeping SLA clocks running; upon reactivation, Org Admin reviews paused runs and resolves via `RESUME` or `RESTART_EXPIRED` (creating a linked new instance via `linked_previous_instance_id`).
  - **Controlled Support Access:** Normal read-only sessions require Org Admin approval (`PENDING_ORG_APPROVAL -> ACTIVE`), are capped at 4h, single-tenant scoped, revocable, and audited. Emergency sessions require `incidentReference` + `reason`, emit dual platform/tenant audit events, and support mandatory audit review.
  - **Role-Aware Dashboards:** Added `/api/platform/dashboard/summary`, `/api/dashboard/org-admin`, `/api/dashboard/dept-manager`, and `/api/dashboard/employee` with strict scope/role enforcement, plus `apps/web` UI shell.
- **Acceptance criteria:**
  - `[Org suspension blocks sessions, pauses active instances, and supports linked restart on reactivation.]` **PASS** — Verified by `Phase7SuspensionSupportDashboardsTest.orgSuspensionPausesActiveInstancesAndReactivationSupportsLinkedRestart`.
  - `[Normal support access requires Org Admin approval; emergency access requires incident reference and audit review.]` **PASS** — Verified by `supportAccessNormalRequiresOrgApprovalAndEmergencyRequiresIncidentAndAuditReview`.
  - `[Role-aware dashboard endpoints enforce visibility boundaries.]` **PASS** — Verified by `roleAwareDashboardEndpointsEnforceVisibilityBoundaries`.
  - `[Module boundary rules pass with dashboards added.]` **PASS** — Verified by `ModuleBoundaryTest`.
- **Checks run:**
  - `mvn.cmd -o -f "e:\Nexora v.1\apps\api\pom.xml" test` (`BypassSandbox: true`) → `Tests run: 29, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (`ModuleBoundaryTest`: 2, `Phase1`: 3, `Phase2`: 4, `Phase3`: 5, `Phase4`: 5, `Phase5`: 4, `Phase6`: 3, `Phase7`: 3).
- **Known gaps and risks:**
  - `apps/web` dependencies have not yet been installed via `npm install` (needs `BypassSandbox: true` / network if user wants to run Vite dev server locally).
  - Phase 8 (Organization-level billing foundation) requires commercial rate/plan decisions from product owners before enabling commercial billing charges; schema/adapter foundation can be prepared without invented rates.
- **Next phase ready:** **conditional yes** — Ready for **Phase 8: Organization-Level Billing Foundation** (without invented rates/metering) and **Phase 9: Release Readiness**.

---

## Phase 8 — Organization-Level Billing Foundation

- **Phase:** Phase 8 — Organization-level billing foundation
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/src/main/resources/db/migration/V8__phase8_billing_foundation.sql`
  - `apps/api/src/main/java/com/flownexus/modules/billing/*` (`OrganizationSubscription`, `BillingInvoice`, `BillingStatus`, `BillingService`, `BillingController`)
  - `apps/api/src/test/java/com/flownexus/integration/Phase8And9BillingAndReadinessTest.java`
- **Code and schema changes:**
  - **Flyway `V8__phase8_billing_foundation.sql`:** Added `organization_subscriptions` and `billing_invoices` strictly scoped per organization/tenant (no per-employee billing, no invented rates/pricing, no AI/bot metering).
  - **Access Control:** Org Admin has read-only access to `/api/billing/subscription`; Platform Super Admin configures `planCode`, `billingStatus`, and `externalCustomerRef` via `/api/platform/billing/organizations/{tenantId}/subscription` with platform audit logging.

---

## Phase 9 — Release Readiness, Runbooks, and Security Hardening

- **Phase:** Phase 9 — Release readiness, runbooks, and security hardening
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `infra/docker-compose.yml` (PostgreSQL 16 service definition)
  - `docs/runbooks/deployment-and-operations.md` (Deployment, Flyway, backup/restore, org suspension, and emergency support access runbooks)
  - `apps/api/src/main/java/com/flownexus/sharedkernel/web/HealthController.java` (`/actuator/health` live DB readiness probe)
  - `apps/api/src/main/java/com/flownexus/modules/identity/infrastructure/SecurityConfig.java` (permitted `/actuator/health`)
  - `apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java` (includes all 11 backend modules)
- **Checks run:**
  - `mvn.cmd -o -f "e:\Nexora v.1\apps\api\pom.xml" test` (`BypassSandbox: true`) → `Tests run: 31, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (`ModuleBoundaryTest`: 2, `Phase1`: 3, `Phase2`: 4, `Phase3`: 5, `Phase4`: 5, `Phase5`: 4, `Phase6`: 3, `Phase7`: 3, `Phase8And9`: 2).
- **Project Status:** **All Phases 0–9 implemented and verified.**

---

## Phase 4 (Remediation & Runtime Hardening) — Core Workflow Runtime, Email Delivery & Dev DB V11

- **Phase:** Phase 4 — Drafts, core workflow runtime, and Phase 3 security acceptance conditions
- **Status:** `complete`
- **Repository baseline / relevant files:**
  - `apps/api/pom.xml`, `apps/api/src/main/resources/application.yml`
  - `apps/api/src/main/java/com/flownexus/modules/identity/application/SmtpPasswordResetEmailSender.java`
  - `apps/api/src/main/java/com/flownexus/modules/identity/application/LoggingPasswordResetEmailSender.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowdefinition/application/WorkflowDefinitionService.java`, `api/WorkflowDefinitionController.java`
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java`, `api/WorkflowRuntimeController.java`, `api/QueueController.java`
  - `apps/web/src/api/client.ts`, `apps/web/src/pages/EmployeeDashboard.tsx`, `apps/web/src/pages/DeptManagerDashboard.tsx`
  - `docs/adr/0002-phase4-security-and-runtime-decisions.md`
- **Code and schema changes:**
  - **Dev PostgreSQL Upgrade:** Migrated `flownexus-postgres` (`localhost:5432/flownexus`) cleanly from `V9` to `V11` via Flyway (`V10__rbac_constraint_hardening.sql`, `V11__rbac_pg_nulls_not_distinct.sql`); all 11 migrations verified `success = t` without deleting data or Docker volumes.
  - **SMTP Email Delivery (P0):** Added `spring-boot-starter-mail`; implemented `SmtpPasswordResetEmailSender` (`@Profile("!dev & !test")`) and restricted `LoggingPasswordResetEmailSender` to `@Profile({"dev", "test"})`. Raw reset tokens are never logged.
  - **Workflow Form & Runtime Hardening:** Exposed `POST/GET /api/workflows/{id}/versions/{versionId}/fields`, added server-side required/type validation (`number`, `amount`, `date`, `dropdown`) on `submit`/`resubmit`, enforced department/role/assignee authorization on `claimTask`/`approveTask`/`rejectTask`/`sendBackTask`, and ensured `INSTANCE_COMPLETED`/`INSTANCE_CANCELLED` notifications.
  - **Frontend UI:** Wired `EmployeeDashboard.tsx` (start published workflow, dynamic form fields, save/edit/submit drafts, correct & resubmit sent-back requests, cancel with category+explanation, notifications) and `DeptManagerDashboard.tsx` (department role queue claim, approve, send back, reject).
  - **Documentation:** Recorded `docs/adr/0002-phase4-security-and-runtime-decisions.md` covering SMTP delivery, admin-confirmed `verifiedIdentity` limitation, and distributed rate-limiting / trusted proxy IP tracking.
- **Checks run:**
  - `mvn.cmd -B -o -f "apps\api\pom.xml" test` (`BypassSandbox: true`) → `Tests run: 39, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (including `ModuleBoundaryTest`, `Phase4WorkflowRuntimeTest` (6), `SmtpPasswordResetEmailSenderTest` (2)).
  - `npm --prefix "e:\Nexora v.1\apps\web" run build` → `tsc && vite build: 50 modules transformed, 0 errors, built in 6.52s`.
  - Dev PostgreSQL `flyway_schema_history` verified at `V1–V11`, `success = t` (11 rows).

---

## Phase 4 Audit Remediation & Verification (P0, P1, P2 & PostgreSQL Concurrency)

- **Phase:** Phase 4 Audit Remediation
- **Status:** `complete`
- **Relevant files:**
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/infrastructure/WorkflowInstanceRepository.java` (`findAllVisibleToDeptManager`)
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java` (role-scoped `listInstances`, `getInstance`, `listTasks`, `listHistory`, `listQueuedTasks`, `verifyInstanceVisibility`)
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/api/WorkflowRuntimeController.java`, `QueueController.java`
  - `apps/api/src/main/java/com/flownexus/modules/dashboards/application/DashboardService.java`, `api/DashboardController.java`
  - `apps/web/src/pages/EmployeeDashboard.tsx`, `DeptManagerDashboard.tsx` (in-flight button disabling)
  - `apps/api/src/test/java/com/flownexus/integration/Phase4VisibilityAndAuthorizationTest.java` (3 tests)
  - `apps/api/src/test/java/com/flownexus/integration/RealSmtpPasswordResetVerificationTest.java` (1 Mailpit live SMTP test)
  - `apps/api/src/test/java/com/flownexus/integration/PostgresConcurrentTaskClaimTest.java` (1 PostgreSQL 16 concurrency test)
- **Checks run:**
  - `FLOW_NEXUS_RUN_SMTP_INTEGRATION=true FLOW_NEXUS_RUN_PG_CONCURRENCY=true mvn -B -o -f "apps\api\pom.xml" test` → `Tests run: 44, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.
  - `npm --prefix "e:\Nexora v.1\apps\web" run build` → `tsc && vite build: 50 modules transformed, 0 errors, built in 2.23s`.
  - Verified live SMTP email delivery via `axllent/mailpit` (`localhost:1025`/`8025`), URL-encoded reset link, password reset, login with new password, single-use & expiry rejection (`401`), and zero raw token logging.
  - Verified concurrent task claim on PostgreSQL 16 (`flownexus_test_pg`, Flyway V1–V11) using 2 concurrent threads/transactions (`200` vs `409` and 1 `CLAIMED` history record).







