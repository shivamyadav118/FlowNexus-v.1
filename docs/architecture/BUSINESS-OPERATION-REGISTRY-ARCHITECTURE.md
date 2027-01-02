# FlowNexus — Canonical Business Operation Registry Architecture & Pilot Implementation Plan

**Document Status:** ARCHITECTURE & PILOT PLAN FOR REVIEW ONLY *(No code or migrations implemented yet)*  
**Target Release:** Post Production-Cleanup (`P-Next`)  
**Baseline Verified:** Spring Boot `3.3.5`, Java `21`, PostgreSQL `16.14` + H2 `2.2.224` (`test` profile), Flyway `V1`–`V28`  
**Preserved Architecture Constraints:** `CR-01`, `CR-02`, `CR-04`, `CR-08`, `CR-10`, `CONF-01`, `AI-WF-DEC-01`, `OS-DEC-09`, `OUTBOX-01`

---

## Table of Contents

1. [Deliverable 1 — Phase 1 Audit & Canonical Business Operation Registry Architecture](#1-deliverable-1--phase-1-audit--canonical-business-operation-registry-architecture)
2. [Deliverable 2 — Existing Code Reuse Matrix](#2-deliverable-2--existing-code-reuse-matrix)
3. [Deliverable 3 — Operation Lifecycle Diagrams](#3-deliverable-3--operation-lifecycle-diagrams)
4. [Deliverable 4 — Security, AI Guardrails & Authorization Model](#4-deliverable-4--security-ai-guardrails--authorization-model)
5. [Deliverable 5 — Pilot Operation Implementation Plan (`MFG_INVENTORY_AVAILABILITY_CHECK`)](#5-deliverable-5--pilot-operation-implementation-plan-mfg_inventory_availability_check)
6. [Deliverable 6 — Migration Design & `V29` Compatibility Review](#6-deliverable-6--migration-design--v29-compatibility-review)
7. [Deliverable 7 — Test & Verification Strategy](#7-deliverable-7--test--verification-strategy)
8. [Deliverable 8 — Risk & Backward Compatibility Report](#8-deliverable-8--risk--backward-compatibility-report)

---

## 1. Deliverable 1 — Phase 1 Audit & Canonical Business Operation Registry Architecture

### 1.1 Source-Verified Phase 1 Audit Findings

Direct inspection of `E:\Nexora v.1\apps\api` and `docs/architecture/` confirms zero Business Operation Registry implementation currently exists in source code or Flyway migrations (`V1`–`V28`). Crucially, the existing codebase provides **five clean extension seams**:

1. **`sharedkernel` Strict Purity ([ModuleBoundaryTest.java](file:///E:/Nexora%20v.1/apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java)):**
   - ArchUnit strictly forbids `com.flownexus.sharedkernel..` from depending on `com.flownexus.modules..` or `org.springframework.data.jpa..`, and forbids domain-specific `*OutcomeEvent` / `*OrderEvent` types (`CR-08`).
   - Safe precedent already exists: `sharedkernel/ai/*PublicationPort.java` (`WorkflowDefinitionPublicationPort`, `OrganizationStructurePublicationPort`, `DashboardConfigPublicationPort`) and `sharedkernel/outbox/OutboxEventHandler.java` define framework-free interfaces and records in `sharedkernel` while owning modules provide adapters.
2. **Acyclic Engine-SPI Pattern ([DashboardWidgetDataProvider.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/dashboardengine/spi/DashboardWidgetDataProvider.java)):**
   - `dashboardengine` owns its SPI interface (`DashboardWidgetDataProvider`) and orchestrates dashboards with zero compile-time knowledge of `manufacturing`, `organization`, `workflowruntime`, or `sla`. Modules such as `manufacturing` (`MfgWidgetAdapter`) register `@Component` SPI beans collected by Spring DI.
3. **Outbox Decoupling ([OutboxDispatcher.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/notifications/application/OutboxDispatcher.java), [WorkflowOutcomeEvent.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/workflowruntime/api/WorkflowOutcomeEvent.java)):**
   - `WorkflowRuntimeService.enterPhase(...)` already emits `WORKFLOW_OUTCOME` (`WorkflowOutcomeEvent`) inside the workflow completion transaction via `NotificationService.recordOutboxEvent(...)`.
   - `OutboxDispatcher` executes a 3-phase flow (`OutboxClaimService` -> out-of-transaction handler execution -> `OutboxAckService`) and `ManufacturingOrderSagaHandler` demonstrates atomic idempotent consumption via `OutboxConsumerDeduplicationService.tryAcquire(...)` (`outbox_consumer_dedup`).
4. **Exact-ID Tenant RBAC ([AuthorizationScopeEvaluator.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/identity/application/AuthorizationScopeEvaluator.java)):**
   - `AuthorizationScopeEvaluator.requireAccess(principal, requiredPermission, target)` verifies active user membership, role permission mapping, and exact-ID `TenantUserRoleScope` match (no downward hierarchy cascade). Notice `ScopeType.DEPARTMENT` requires `target.departmentId()` to match `scope.getDepartmentId()` exactly; when `target` is `ResourceTargetDescriptor.forOrganization(tenantId)` (`departmentId == null`), department-only grants evaluate to `false`.
5. **Immutable AI Proposal Gate ([AiConfiguratorService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/aiconfigurator/application/AiConfiguratorService.java)):**
   - External AI calls execute cleanly inside `TransactionTemplate` *after* HTTP LLM generation (`CR-01`), create immutable `AiProposalVersion` snapshots (`CR-04`), block edits after approval by superseding versions, reject `OS-DEC-09` reporting-line candidates, and enforce `CONF-01` / `AI-WF-DEC-01` by publishing only `APPROVED` versions via `sharedkernel.ai` generic publication ports.
6. **H2 vs. PostgreSQL Migration Split (`db/migration/` vs `db/postgresql/`):**
   - Migrations `V11`, `V15`, `V18`, and `V22` live under `apps/api/src/main/resources/db/postgresql/` specifically because H2 (`MODE=PostgreSQL`) does not support PostgreSQL `CREATE UNIQUE INDEX ... WHERE ...` partial unique index syntax or GIST exclusion constraints.

---

### 1.2 Target Module & Package Topology

To maintain acyclic dependencies (`CR-02`), registry contracts split cleanly between **pure contracts (`sharedkernel`)**, **governance/orchestration (`modules.operationregistry`)**, and **capability handlers (owning domain modules)**:

```text
com.flownexus.sharedkernel.operations          [Zero JPA, Zero module deps — ArchUnit-pure]
 ├── BusinessOperationDescriptor               (record: code, ownership, schemas, policies)
 ├── BusinessOperationHandler                  (SPI interface implemented by business modules)
 ├── OperationCatalogPort                      (read-only discovery port for AI / WorkflowDef)
 ├── BusinessOperationInvocationPort           (safe invocation port for WorkflowRuntime)
 ├── OperationExecutionContext                 (verified tenant/actor/payload/idempotency ctx)
 ├── OperationExecutionResult                  (status, filtered output JSON, failure/error code)
 ├── OperationExecutionMode                    (READ_ONLY, WRITE_DIRECT_AUTHORIZED, APPROVAL_GATED)
 ├── ApprovalRequirement                       (NONE, OPTIONAL, MANDATORY)
 └── IdempotencyPolicy                         (NONE, KEY_REQUIRED_FOR_WRITE, KEY_MANDATORY)

com.flownexus.modules.operationregistry        [New cohesive module; depends ONLY on sharedkernel, audit, identity, notifications, workflowdefinition, workflowruntime SPIs]
 ├── api/OperationRegistryController           (REST: /api/v1/operations/**)
 ├── api/OperationExecutionEvent               (Module-owned Outbox event DTO, CR-08)
 ├── application/OperationCatalogService       (Discovery merge + startup uniqueness validation)
 ├── application/OperationSchemaValidator      (Deterministic JSON Schema validation)
 ├── application/OperationBindingService       (Tenant config & immutable workflow bindings)
 ├── application/OperationExecutionService     (Authorizes, validates, deduplicates, executes, audits)
 ├── application/OperationOutcomeOutboxHandler (Implements OutboxEventHandler for approval callbacks)
 ├── domain/BusinessOperationConfig            (@Entity business_operation_configs)
 ├── domain/BusinessOperationBinding           (@Entity business_operation_bindings)
 ├── domain/BusinessOperationExecution         (@Entity business_operation_executions)
 └── infrastructure/*Repository                (Spring Data JPA repositories)

Owning Business Modules (e.g. manufacturing, later organization, reportingexport)
 └── @Component handlers implementing BusinessOperationHandler (depend ONLY on sharedkernel.operations)
```

> **ArchUnit Enforcement Extension:**
> 1. `aiconfigurator` may depend ONLY on `sharedkernel.operations` (`OperationCatalogPort`), **never** on `operationregistry.application/infrastructure`, `OperationExecutionService`, or `manufacturing`.
> 2. `operationregistry` must **never** depend on `manufacturing.*`, `aiconfigurator.*`, `documentintelligence.*`, or other business modules' `.infrastructure..` packages.
> 3. `workflowruntime` depends ONLY on `sharedkernel.operations` (`BusinessOperationInvocationPort`), never on `manufacturing`.

---

### 1.3 Canonical `BusinessOperationDescriptor` Contract

Every registered capability is declared in code as an immutable Spring-managed `BusinessOperationHandler` returning a `BusinessOperationDescriptor`:

| Field | Type | Validation / Invariant |
|---|---|---|
| `operationCode` | `String` | Globally unique uppercase canonical token `^[A-Z][A-Z0-9_]{2,63}$` (e.g., `MFG_INVENTORY_AVAILABILITY_CHECK`). Verified unique across all DI handlers at application startup (fail-fast `IllegalStateException`). |
| `moduleOwnership` | `String` | Owning bounded context (e.g., `manufacturing`, `organization`, `reportingexport`). |
| `displayName` | `String` | Human-readable title (e.g., `"Check Manufacturing Inventory Availability"`). |
| `description` | `String` | Concise business & AI-discovery description of inputs, behavior, and side effects. |
| `contractVersion` | `int` | Monotonic integer (`>= 1`) governing breaking schema changes (`v1`, `v2`). |
| `inputSchemaJson` | `String` | Strict JSON Schema (`Draft 2020-12` subset): `type=object`, explicit `properties`, `required[]`, bounds (`minimum`, `maxLength`, `pattern`, `enum`), `additionalProperties: false`. |
| `outputSchemaJson` | `String` | Output JSON Schema documenting returned fields & masking guarantees (`sensitiveFields` omitted). |
| `supportedScopes` | `Set<ScopeType>` | Permitted authorization scopes from `sharedkernel.security.ScopeType` (e.g., `ORGANIZATION`, `DEPARTMENT`, `RESOURCE`). Never `PLATFORM`. |
| `requiredPermission` | `String` | Canonical `permissions.code` string enforced via `AuthorizationEvaluator` (e.g., `MFG_INVENTORY_READ`). |
| `executionMode` | `OperationExecutionMode` | `READ_ONLY`, `WRITE_DIRECT_AUTHORIZED`, or `APPROVAL_GATED`. |
| `approvalRequirement` | `ApprovalRequirement` | Baseline minimum policy: `NONE`, `OPTIONAL`, or `MANDATORY`. Tenants may tighten (`NONE/OPTIONAL -> MANDATORY`), never weaken (`MANDATORY -> NONE`). |
| `idempotencyPolicy` | `IdempotencyPolicy` | `NONE` (safe read-only queries), `KEY_REQUIRED_FOR_WRITE`, or `KEY_MANDATORY`. |
| `auditPolicy` | `AuditPolicy` | `ALWAYS`, `ON_WRITE_OR_DENY`, or `SUMMARY_ONLY` + `sensitiveInputKeys` redacted before audit persistence. |
| `handlerBeanRef` | Class ref | Executed directly via Spring bean implementing `BusinessOperationHandler.execute(ctx)` — zero dynamic classloading. |
| `errorAndOutcomeContract` | `OperationOutcomeContract` | Standardized domain error codes (`VALIDATION_ERROR`, `INSUFFICIENT_STOCK`, `APPROVAL_REQUIRED`, `IDEMPOTENCY_CONFLICT`) and optional `outcomeEventType` for Outbox emission. |

---

### 1.4 Clean Separation of the Six Operational Concerns

1. **Operation Discovery (Global Code Catalog):** Read-only metadata synthesized from Spring `List<BusinessOperationHandler>` (`OperationCatalogService`). Exposes schemas, permissions, and baseline approval requirements without mutating state or leaking tenant secrets.
2. **Tenant-Specific Configuration (`BusinessOperationConfig`):** Stored per `(tenant_id, operation_code)`. Controls `enabled` (`true`/`false`), tenant `config_json` (e.g., default lookahead/threshold policy), `approval_mode_override` (strictly monotonic tightening only), and contract version pin. Managed only by authorized Org Admins (`OPERATION_CONFIG_MANAGE`).
3. **Workflow Binding (`BusinessOperationBinding`):** Stored per `(tenant_id, operation_code)` as immutable versioned rows (`binding_version`). Binds a code-registered operation to a tenant's **own** `PUBLISHED` `workflow_definition_id` and `workflow_version_id`, plus optional parameter-mapping template (`mapping_json`). Does **not** modify `WorkflowDefinition` or `WorkflowVersion` semantics.
4. **Operation Execution (`OperationExecutionService`):** Synchronous validated execution path for `READ_ONLY` operations, `WRITE_DIRECT_AUTHORIZED` calls without mandatory approval, or internal post-approval fulfillment triggered by `OperationOutcomeOutboxHandler`. Enforces tenant active check -> enabled config check -> `AuthorizationEvaluator` -> JSON Schema validation -> Idempotency lock/check -> `handler.execute(ctx)` -> output sanitization -> audit & Outbox record.
5. **Approval Orchestration (`APPROVAL_GATED` & Workflow Runtime):** For operations where effective approval is `MANDATORY` (baseline or tenant-tightened):
   - Direct `/execute` without an approved execution ticket returns `409 Conflict` (`APPROVAL_REQUIRED`) instead of mutating business state.
   - Submission endpoint (`POST /api/v1/operations/{code}/requests`) persists a `PENDING_APPROVAL` `BusinessOperationExecution` record, validates input schema upfront, verifies active `BusinessOperationBinding` (`PUBLISHED` workflow version), creates & submits a `WorkflowInstance` via `WorkflowRuntimeService` passing execution metadata, and commits locally (`CR-01`).
   - Human actors resolve tasks via existing `/api/queues/tasks/**` and `/api/instances/**` flows.
6. **Outcome Event Publication (`Outbox` + `CR-08`):**
   - Workflow terminal decision emits existing `WorkflowOutcomeEvent` (`WORKFLOW_OUTCOME`) via `NotificationService.recordOutboxEvent(...)` (`outbox_events`).
   - `OperationOutcomeOutboxHandler` consumes via `OutboxConsumerDeduplicationService`, runs post-approval `handler.execute(...)` cleanly on `APPROVED`, marks `COMPLETED`/`REJECTED`, and records a generic `OPERATION_EXECUTION_COMPLETED` / `OPERATION_EXECUTION_FAILED` outbox event (`OperationExecutionEvent` in `operationregistry.api`).

---

## 2. Deliverable 2 — Existing Code Reuse Matrix

| Existing Component | File Path | Strategy | Integration & Reuse Notes |
|---|---|---|---|
| `OutboxEnvelope` & `OutboxEventHandler` | [OutboxEnvelope.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/sharedkernel/outbox/OutboxEnvelope.java) | **REUSE DIRECTLY** | Use verbatim for async approval outcome callbacks and registry execution outcome events (`CR-08`). |
| `OutboxDispatcher` & `OutboxConsumerDeduplicationService` | [OutboxDispatcher.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/notifications/application/OutboxDispatcher.java) | **REUSE DIRECTLY** | Handles 3-phase claim/dispatch/ack, lease expiry recovery, backoff/DLQ (`V20`), and consumer-side atomic deduplication. |
| `NotificationService.recordOutboxEvent` | [NotificationService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/notifications/application/NotificationService.java) | **REUSE DIRECTLY** | Persists domain & operation outcome events inside local ACID transaction alongside MDC `correlationId`. |
| `AuthorizationEvaluator` & `AuthorizationScopeEvaluator` | [AuthorizationScopeEvaluator.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/identity/application/AuthorizationScopeEvaluator.java) | **REUSE DIRECTLY** | Authorizes every registry config edit and operation execution using active user + exact-ID `ScopeType` rules. |
| `ResourceTargetDescriptor` | [ResourceTargetDescriptor.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/sharedkernel/security/ResourceTargetDescriptor.java) | **REUSE DIRECTLY** | Carries `tenantId`, `departmentId`, `resourceType`, etc. into `AuthorizationEvaluator` checks. |
| `TenantContext` & `RoleConstants` | [RoleConstants.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/sharedkernel/security/RoleConstants.java) | **REUSE DIRECTLY** | Server-side source of authenticated principal (`tenantId`, `organizationId`, `actorId`, `roles`). Never trusts client headers/IDs. |
| `OrganizationStatusPort` | `sharedkernel/security/OrganizationStatusPort.java` | **REUSE DIRECTLY** | Reject execution if tenant status is `SUSPENDED` or `PENDING_ACTIVATION`. |
| `AuditService` | [AuditService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/audit/application/AuditService.java) | **REUSE DIRECTLY** | Records append-only `AuditScope.TENANT` events for config changes, bindings, denials, and executions (`findTenantScopedEvents` hides `PLATFORM` events & `metadataJson`). |
| `WorkflowDefinitionService` & `WorkflowDefinition`/`Version` | [WorkflowDefinition.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/workflowdefinition/domain/WorkflowDefinition.java) | **EXTEND / QUERY READ-ONLY** | Query to verify bound definition belongs to `tenantId`, status is `PUBLISHED`, and pinned `WorkflowVersion` is `PUBLISHED`. No table schema break. |
| `WorkflowRuntimeService` & `WorkflowOutcomeEvent` | [WorkflowRuntimeService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java) | **EXTEND VIA PORT** | Reuse `createDraft` + `submit` for approval-gated operations; optionally invoke registered operations at `WorkflowPhase` service tasks in future phases via `BusinessOperationInvocationPort`. |
| `AiConfiguratorService` | [AiConfiguratorService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/aiconfigurator/application/AiConfiguratorService.java) | **EXTEND VALIDATOR ONLY** | Query `OperationCatalogPort` read-only during `validateProposalJson` so AI-generated workflows/bindings may reference ONLY valid registered `operationCode`s (`CONF-01`, `AI-WF-DEC-01`). |
| `ManufacturingService` | [ManufacturingService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/manufacturing/application/ManufacturingService.java) | **REUSE / WRAP ADAPTER** | Reuse `productRepo`, `bomRepo`, `ledgerRepo` directly for read-only availability checks (Pilot) and existing Saga write methods later without duplicating domain rules. |
| `ManufacturingOrderSagaHandler` | [ManufacturingOrderSagaHandler.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/manufacturing/application/ManufacturingOrderSagaHandler.java) | **KEEP UNCHANGED (REFERENCE)** | Preserve intact for existing Manufacturing Sales Order saga; serves as reference pattern for `OperationOutcomeOutboxHandler`. |
| `GlobalExceptionHandler` | [GlobalExceptionHandler.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/sharedkernel/exception/GlobalExceptionHandler.java) | **EXTEND SET** | Add `uq_biz_op_*` constraint names to existing conflict constraint mapping so concurrent binding/idempotency races return clean HTTP `409 Conflict`. |

---

## 3. Deliverable 3 — Operation Lifecycle Diagrams

### 3.1 Discovery, Governance & Execution Paths

```mermaid
flowchart TB
    subgraph "1. Design Time & AI Governance (No Direct Execution)"
        H["Module Handlers (@Component BusinessOperationHandler)"] -->|DI Registration & Startup Validation| REG["OperationCatalogService (In-Memory Immutable Catalog)"]
        AI["AI Configurator (Document -> AiProposalVersion)"] -->|Read-Only Metadata Lookup| REG
        AI -->|CONF-01 / AI-WF-DEC-01 Review| HUM["Org Admin Approves & Publishes Binding / Draft"]
        ADMIN["Org Admin Console"] -->|PUT config / PUT binding| DB[("business_operation_configs & bindings (V29/V30)")]
    end

    subgraph "2. Synchronous Execution (READ_ONLY / Pre-Authorized Direct)"
        CALL["REST / WorkflowCaller (/execute)"] --> SEC["TenantContext + Active Org/User + AuthorizationEvaluator"]
        SEC --> VAL["Tenant Enabled + Input JSON Schema + Approval Gate Check"]
        VAL -->|READ_ONLY or NONE/APPROVED| IDEM["Idempotency Guard (tenant, code, key, sha256)"]
        IDEM --> EXEC["Local ACID Tx: BusinessOperationHandler.execute(ctx)"]
        EXEC --> OUT["Sanitize Output + AuditService + OutboxEnvelope"]
    end

    subgraph "3. Asynchronous Approval Orchestration (APPROVAL_GATED)"
        VAL -->|Approval MANDATORY| REQ["Persist PENDING_APPROVAL Execution + Resolve Active WorkflowBinding"]
        REQ -->|Short ACID Tx| WFS["WorkflowRuntimeService.createDraft + submit (Pinned Published Version)"]
        WFS -->|Human Claim/Approve| WFEND["Workflow END -> Record WORKFLOW_OUTCOME in outbox_events"]
        WFEND -->|3-Phase OutboxDispatcher| DEDUP["OperationOutcomeOutboxHandler + OutboxConsumerDeduplicationService"]
        DEDUP -->|APPROVED| EXEC
        DEDUP -->|REJECTED/CANCELLED| REJ["Mark Execution REJECTED + Audit"]
    end
```

### 3.2 Transaction & Idempotency Boundary (`CR-01` & `OUTBOX-01`)

1. External AI calls **never** open a database transaction (`generateFromDocument` runs AI inference outside `txTemplate`).
2. Every database mutation inside Discovery/Config/Binding/Execution/Outbox Ack runs inside a bounded single-PostgreSQL-transaction step.
3. No handler holds locks across HTTP boundaries or triggers synchronous downstream module calls inside an unrelated lock scope (`CR-18`).

---

## 4. Deliverable 4 — Security, AI Guardrails & Authorization Model

| Control Objective | Enforcement Mechanism | Verification Source |
|---|---|---|
| **1. AI Cannot Execute Arbitrary Code** | Handlers are statically compiled Spring `@Component` beans injected via `List<BusinessOperationHandler>`. No reflection (`Class.forName`), SpEL expression execution on user input, dynamic scripts, or dynamic SQL exist. | Startup DI registry + static scan + ArchUnit |
| **2. AI Cannot Invoke Unregistered Operations** | `aiconfigurator` depends only on read-only `OperationCatalogPort` (cannot inject `OperationExecutionService`). AI proposal validation rejects any `operationCode` not present in code catalog. At runtime, unknown `operationCode` returns `404` fail-closed. | ArchUnit rule + `AiConfiguratorService.validateProposalJson` + runtime test |
| **3. Server-Side Tenant & Actor Context** | `tenantId`, `organizationId`, `actorId`, and roles originate strictly from verified JWT via `TenantContext.requireTenantPrincipal()`. Client-supplied `tenantId` / `actorId` fields are ignored or cause `ResourceNotFoundException` (`404`) on mismatch. Active org & active user verified before execution. | `JwtAuthenticationFilter` + `AuthorizationScopeEvaluator` |
| **4. Required Permission & Exact-ID Scope Enforcement** | Every execution resolves `descriptor.requiredPermission()` and validates `AuthorizationEvaluator.requireAccess(principal, perm, target)`. Only `ScopeType` values declared in `descriptor.supportedScopes()` are accepted. Department-only users cannot escalate to org-wide SKUs by omitting or spoofing `departmentId`. | `AuthorizationScopeEvaluator` + `V29` seeded permissions |
| **5. Input Contract Validation** | Requests undergo strict JSON Schema check (`OperationSchemaValidator`: missing required fields, wrong JSON types, numeric/length range violations, enum violations, and `additionalProperties: false` unknown properties all fail with HTTP `400 Bad Request`). | Schema validator unit + integration tests |
| **6. Sensitive Output Protection** | Response projection adheres to `descriptor.outputSchemaJson` (e.g., excludes internal optimistic version counters, internal ledger PKs unless needed, tokens, PII). Denied attempts audit cleanly via `AuthorizationScopeEvaluator`; tenant `GET /api/audit/events` enforces `AuditScope.TENANT` and omits `metadataJson`. | Controller DTO mapping + `AuditService.findTenantScopedEvents` |
| **7. Unbypassable Human Approval** | If `descriptor.approvalRequirement() == MANDATORY`, tenant config edits & AI proposals **cannot** set `approval_override = NONE` (rejected with `400 Bad Request`). Direct `/execute` without an `APPROVED` workflow execution ticket fails with `409 Conflict` (`APPROVAL_REQUIRED`). `CONF-01` & `AI-WF-DEC-01` remain enforced for all AI proposals. | Service invariant + DB check constraint + integration test |
| **8. Retry Idempotency** | Write operations require `Idempotency-Key`. Key lookup keys off `(tenant_id, operation_code, idempotency_key)` and compares request `payload_sha256`: identical hash replays stored result; differing payload raises `409 Conflict`. Outbox callbacks use `OutboxConsumerDeduplicationService`. | Unique constraint `(tenant_id, operation_code, idempotency_key)` + PG concurrency test |
| **9. Complete Auditability** | Config mutations, workflow bindings, permitted operation executions, rejected inputs/approvals, and denied accesses emit `AuditService.recordTenantEvent(...)` (`AuditScope.TENANT`) without storing secrets or raw PII in audit columns. | Integration test assertions on `audit_events` |

---

## 5. Deliverable 5 — Pilot Operation Implementation Plan (`MFG_INVENTORY_AVAILABILITY_CHECK`)

Before exposing write/mutating registered operations, implement a **single read-only pilot capability**: checking inventory availability (direct SKU ledger + optional finished-good BOM component readiness) backed by existing manufacturing tables.

### 5.1 Existing Services & Repositories Reused

- **Domain Service:** [ManufacturingService.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/manufacturing/application/ManufacturingService.java) — add a new read-only `@Transactional(readOnly = true)` query method `checkInventoryAvailability(UUID tenantId, UUID productId, String sku, long requestedQty)` that queries existing:
  - `MfgProductRepository` (`findByIdAndTenantId`, `findByTenantIdAndSku`)
  - `MfgInventoryLedgerRepository` (`findByTenantIdAndProductId` — non-locking read!)
  - `MfgBomItemRepository` (`findAllByTenantIdAndFinishedProductIdAndActiveTrueOrderByComponentProductIdAsc`)
- **Zero Writes:** Does NOT acquire `PESSIMISTIC_WRITE` locks, mutate `mfg_inventory_ledger`, create reservations, or raise Purchase Requisitions.

### 5.2 Pilot Registry Descriptor

| Attribute | Pilot Value |
|---|---|
| `operationCode` | `"MFG_INVENTORY_AVAILABILITY_CHECK"` |
| `moduleOwnership` | `"manufacturing"` |
| `displayName` | `"Check Manufacturing Inventory Availability"` |
| `description` | `"Checks available, reserved, reorder threshold, and BOM component shortage status for a SKU or product without reserving stock."` |
| `contractVersion` | `1` |
| `executionMode` | `OperationExecutionMode.READ_ONLY` |
| `approvalRequirement` | `ApprovalRequirement.NONE` |
| `idempotencyPolicy` | `IdempotencyPolicy.NONE` |
| `auditPolicy` | `AuditPolicy.ALWAYS` (logs execution count/actor without mutating data) |
| `supportedScopes` | `Set.of(ScopeType.ORGANIZATION)` *(v1 `mfg_inventory_ledger` is organization/tenant-scoped; prevents department-scope spoofing against shared warehouse stock)* |
| `requiredPermission` | `"MFG_INVENTORY_READ"` |
| `outcomeEventType` | `null` *(read-only query; does not flood `outbox_events`)* |

### 5.3 Handler Interface & Manufacturing Adapter

```java
// sharedkernel.operations
public interface BusinessOperationHandler {
    BusinessOperationDescriptor descriptor();
    OperationExecutionResult execute(OperationExecutionContext context);
}

// manufacturing.application
@Component
public class MfgInventoryAvailabilityHandler implements BusinessOperationHandler {
    private final ManufacturingService manufacturingService;
    private final ObjectMapper objectMapper;
    // Parses validated input DTO (productId OR sku, requestedQty >= 1),
    // calls manufacturingService.checkInventoryAvailability(context.tenantId(), ...),
    // returns structured OperationExecutionResult JSON.
}
```

### 5.4 Versioned Input & Output Contracts (JSON Schemas v1)

**Input Contract (`inputSchemaJson`):**
- Requires either `productId` (UUID string) **or** `sku` (non-blank string, max 64 chars, pattern `^[A-Za-z0-9_-]+$`), plus `requestedQty` (`integer`, `minimum: 1`, `maximum: 10000000`).
- Rejects `additionalProperties: false` (e.g., rejects injected `tenantId` or unexpected fields with `400 Bad Request`).

**Output Contract (`outputSchemaJson`):**
```json
{
  "productId": "uuid",
  "sku": "FAN-100",
  "name": "Ceiling Fan 48in",
  "productType": "FINISHED_GOOD",
  "uomCode": "PCS",
  "active": true,
  "requestedQty": 100,
  "availableQty": 40,
  "reservedQty": 10,
  "reorderLevel": 50,
  "lowStock": true,
  "sufficientDirect": false,
  "shortageQty": 60,
  "bomComponentsChecked": true,
  "allBomComponentsSufficient": false,
  "components": [
    {
      "componentProductId": "uuid",
      "componentSku": "MOTOR-01",
      "requiredQty": 100,
      "availableQty": 100,
      "shortageQty": 0,
      "sufficient": true
    }
  ]
}
```
*(No internal database row lock metadata, optimistic `version`, or cross-tenant IDs exposed.)*

### 5.5 API Discovery & Execution Surface (Pilot Endpoints)

| Method & Path | Required Authorities | Behavior |
|---|---|---|
| `GET /api/v1/operations/registry` | `SCOPE_TENANT` and (`OPERATION_REGISTRY_READ` or `ROLE_TENANT_ORG_ADMIN`) | Lists code-registered descriptors merged with tenant `business_operation_configs` (`enabled`, effective approval mode, active bound workflow version if any). |
| `GET /api/v1/operations/registry/{operationCode}` | `SCOPE_TENANT` and (`OPERATION_REGISTRY_READ` or `ROLE_TENANT_ORG_ADMIN`) | Returns full JSON schemas and scope/permission requirements for one operation (`404` if unregistered). |
| `POST /api/v1/operations/{operationCode}/execute` | `SCOPE_TENANT` + dynamic `AuthorizationEvaluator` for `descriptor.requiredPermission()` | Validates tenant active -> config enabled -> `MFG_INVENTORY_READ` + `ScopeType.ORGANIZATION` -> JSON input schema -> invokes `MfgInventoryAvailabilityHandler` -> audits & returns output DTO. |
| `PUT /api/v1/operations/{operationCode}/config` | `SCOPE_TENANT` + `OPERATION_CONFIG_MANAGE` (`ROLE_TENANT_ORG_ADMIN`) | Enables/disables operation for the tenant or tightens approval mode (`NONE -> MANDATORY` permitted; weakening blocked). *(In pilot, disabled by default or seeded `enabled=true` per explicit admin toggle rule — recommended: require explicit Org Admin opt-in or default disabled unless enabled for tenant!).* |

> **Design Decision Needed Before Pilot Implementation:** Should `MFG_INVENTORY_AVAILABILITY_CHECK` default to **enabled** (`DEFAULT_ENABLED` opt-out) or **disabled until Org Admin enables** (`DEFAULT_DISABLED` opt-in)? For strict multi-tenant industry independence (IT/service organizations don't need Manufacturing operations cluttering their catalog by default), **`DEFAULT_DISABLED` (opt-in via `PUT /config`)** aligns best with FlowNexus's industry-independent product vision and is recommended!

### 5.6 Workflow & AI Integration Boundaries in the Pilot

- **Workflow Integration:** `WorkflowDefinitionService` / `WorkflowGraphValidator` remains unchanged in the pilot. Future workflow pre-check service tasks or parameter bindings will bind only via `business_operation_bindings` pinning an immutable `PUBLISHED` `WorkflowVersion`.
- **AI Integration:** `AiConfiguratorService` queries `OperationCatalogPort` read-only so AI proposals can recommend `"Use MFG_INVENTORY_AVAILABILITY_CHECK before sales order approval"`, while remaining completely unable to call `OperationExecutionService.execute(...)` or auto-enable `business_operation_configs`.

---

## 6. Deliverable 6 — Migration Design & `V29` Compatibility Review

### 6.1 Flyway Split: ANSI `V29` + PostgreSQL-Specific `V30`

Inspection of `V11`, `V15`, `V18`, and `V22` proves FlowNexus runs H2 (`test` profile) using `classpath:db/migration` ONLY and PostgreSQL 16.14 using `classpath:db/migration,classpath:db/postgresql`. Putting PostgreSQL-only syntax (`CREATE UNIQUE INDEX ... WHERE ...` or regex `~`) inside `db/migration/` breaks H2 test startup immediately.

Therefore, the migration **must** follow the established `V14/V15`, `V17/V18`, `V21/V22` split:
- **`db/migration/V29__business_operation_registry.sql`** — Strictly H2 2.2 + PostgreSQL 16 compatible ANSI SQL.
- **`db/postgresql/V30__business_operation_registry_pg_constraints.sql`** — PostgreSQL partial unique index + strict format `CHECK` constraints.

### 6.2 Proposed `V29__business_operation_registry.sql` Design (For Approval)

1. **Composite Tenant Unique Keys on Workflow Tables (Following Exact `V14` Pattern):**
   - `workflow_definitions` and `workflow_versions` (`V3`) already enforce `tenant_id UUID NOT NULL` and primary key `id UUID`. Adding composite unique keys enables SQL-enforced tenant and definition consistency on bindings without breaking any existing table:
     ```sql
     ALTER TABLE workflow_definitions
         ADD CONSTRAINT uq_wf_def_tenant_id UNIQUE (tenant_id, id);

     ALTER TABLE workflow_versions
         ADD CONSTRAINT uq_wf_ver_tenant_def_id UNIQUE (tenant_id, workflow_definition_id, id);
     ```
2. **`business_operation_configs` (Tenant Configuration Table):**
   - `id UUID PRIMARY KEY`
   - `tenant_id UUID NOT NULL REFERENCES organizations (tenant_id)`
   - `organization_id UUID NOT NULL REFERENCES organizations (id)`
   - `operation_code VARCHAR(64) NOT NULL`
   - `enabled BOOLEAN NOT NULL DEFAULT FALSE`
   - `approval_override VARCHAR(24)` (`CHECK (approval_override IS NULL OR approval_override IN ('NONE','OPTIONAL','MANDATORY'))`)
   - `pinned_contract_version INTEGER` (`CHECK (pinned_contract_version IS NULL OR pinned_contract_version >= 1)`)
   - `config_json TEXT`
   - `updated_by UUID`
   - `created_at TIMESTAMP WITH TIME ZONE NOT NULL`
   - `updated_at TIMESTAMP WITH TIME ZONE NOT NULL`
   - `CONSTRAINT uq_biz_op_cfg_tenant_code UNIQUE (tenant_id, operation_code)`
3. **`business_operation_bindings` (Immutable Versioned Workflow Bindings):**
   - `id UUID PRIMARY KEY`
   - `tenant_id UUID NOT NULL REFERENCES organizations (tenant_id)`
   - `organization_id UUID NOT NULL REFERENCES organizations (id)`
   - `operation_code VARCHAR(64) NOT NULL`
   - `binding_version INTEGER NOT NULL` (`>= 1`)
   - `workflow_definition_id UUID NOT NULL`
   - `workflow_version_id UUID NOT NULL` *(Always pinned immutably to a PUBLISHED version, matching `WorkflowInstance.workflow_version_id` semantics)*
   - `status VARCHAR(24) NOT NULL` (`CHECK (status IN ('ACTIVE','SUPERSEDED','REVOKED'))`)
   - `active_slot_code VARCHAR(64)` *(Optional Pattern B — see Section 6.3!)*
   - `mapping_json TEXT`
   - `created_by UUID NOT NULL`
   - `created_at TIMESTAMP WITH TIME ZONE NOT NULL`
   - `updated_at TIMESTAMP WITH TIME ZONE NOT NULL`
   - `CONSTRAINT uq_biz_op_bind_ver UNIQUE (tenant_id, operation_code, binding_version)`
   - **Strict Cross-Tenant & Cross-Definition FK Enforcement:**
     ```sql
     CONSTRAINT fk_biz_op_bind_cfg FOREIGN KEY (tenant_id, operation_code)
         REFERENCES business_operation_configs (tenant_id, operation_code),
     CONSTRAINT fk_biz_op_bind_wf_def FOREIGN KEY (tenant_id, workflow_definition_id)
         REFERENCES workflow_definitions (tenant_id, id),
     CONSTRAINT fk_biz_op_bind_wf_ver FOREIGN KEY (tenant_id, workflow_definition_id, workflow_version_id)
         REFERENCES workflow_versions (tenant_id, workflow_definition_id, id)
     ```
     *Guarantee:* Mathematically prevents Tenant A from binding Tenant B's workflow OR binding `workflow_version_id` belonging to a different `workflow_definition_id`!
4. **`business_operation_executions` (Idempotency, Payload Hash & Async Tracking):**
   - `id UUID PRIMARY KEY`
   - `tenant_id UUID NOT NULL REFERENCES organizations (tenant_id)`
   - `organization_id UUID NOT NULL REFERENCES organizations (id)`
   - `operation_code VARCHAR(64) NOT NULL`
   - `contract_version INTEGER NOT NULL`
   - `binding_id UUID REFERENCES business_operation_bindings (id)`
   - `workflow_instance_id UUID REFERENCES workflow_instances (id)`
   - `idempotency_key VARCHAR(128)`
   - `payload_sha256 VARCHAR(64)`
   - `status VARCHAR(32) NOT NULL` (`CHECK (status IN ('PENDING_APPROVAL','SUCCEEDED','FAILED','REJECTED','CANCELLED'))`)
   - `output_json TEXT`
   - `error_code VARCHAR(64)`
   - `actor_id UUID NOT NULL`
   - `created_at TIMESTAMP WITH TIME ZONE NOT NULL`
   - `completed_at TIMESTAMP WITH TIME ZONE`
   - `CONSTRAINT uq_biz_op_exec_idem UNIQUE (tenant_id, operation_code, idempotency_key)` *(Note: standard SQL allows multiple `NULL` `idempotency_key` rows for `READ_ONLY` operations without keys in both H2 and PostgreSQL 16 default `NULLS DISTINCT`!)*
   - Index `idx_biz_op_exec_wf ON business_operation_executions (tenant_id, workflow_instance_id)`.
5. **Collision-Free RBAC Permission Seeds (`20000000-...-0014..0016`):**
   - `20000000-0000-0000-0000-000000000014`: `OPERATION_REGISTRY_READ` (`TENANT`) -> mapped to `ROLE_TENANT_ORG_ADMIN`, `ROLE_TENANT_DEPT_MANAGER` (`30000000-...-0017`, `0018`).
   - `20000000-0000-0000-0000-000000000015`: `OPERATION_CONFIG_MANAGE` (`TENANT`) -> mapped strictly to `ROLE_TENANT_ORG_ADMIN` (`30000000-...-0019`).
   - `20000000-0000-0000-0000-000000000016`: `MFG_INVENTORY_READ` (`TENANT`) -> mapped to `ROLE_TENANT_ORG_ADMIN` (`30000000-...-0020`). (Custom roles and department managers may be explicitly granted `MFG_INVENTORY_READ` + `ScopeType.ORGANIZATION` via existing RBAC management APIs.)

### 6.3 Partial Unique Index Handling Across H2 & PostgreSQL

Two architectural alternatives exist for enforcing **"at most one `ACTIVE` workflow binding per `(tenant_id, operation_code)`"**:

- **Pattern A (Repo-Standard `db/postgresql/V30` Partial Index — Same as `V17/V18` and `V21/V22`):**
  - `V29` creates lookup index `CREATE INDEX idx_biz_op_bind_active ON business_operation_bindings (tenant_id, operation_code, status);` and service acquires `PESSIMISTIC_WRITE` lock on the parent `business_operation_configs` row before superseding the old `ACTIVE` binding and inserting the new `ACTIVE` row.
  - `db/postgresql/V30__business_operation_registry_pg_constraints.sql` enforces DB-level uniqueness in PostgreSQL 16:
    ```sql
    CREATE UNIQUE INDEX uq_biz_op_binding_single_active
        ON business_operation_bindings (tenant_id, operation_code)
        WHERE status = 'ACTIVE';

    ALTER TABLE business_operation_configs
        ADD CONSTRAINT chk_biz_op_code_format CHECK (operation_code ~ '^[A-Z][A-Z0-9_]{2,63}$');
    ```
- **Pattern B (H2 + PostgreSQL Dual-Enforced `active_slot_code` Column — Even Stronger Under H2):**
  - Add `active_slot_code VARCHAR(64)` on `business_operation_bindings` with ANSI constraint:
    `CHECK ((status = 'ACTIVE' AND active_slot_code = operation_code) OR (status <> 'ACTIVE' AND active_slot_code IS NULL))`
    and `CONSTRAINT uq_biz_op_bind_active_slot UNIQUE (tenant_id, active_slot_code)`.
  - Because `NULL` values do not conflict in unique constraints (`NULLS DISTINCT` default in both H2 and PostgreSQL 16), BOTH H2 tests and PostgreSQL 16 reject concurrent duplicate `ACTIVE` bindings deterministically at the SQL layer!
- **Recommendation:** Adopt **Pattern A + `V30`**, or combine **Pattern B inside `V29` + format regex in `V30`**, and register `uq_biz_op_bind_single_active` / `uq_biz_op_bind_active_slot` and `uq_biz_op_exec_idem` inside `GlobalExceptionHandler` so DB races translate to HTTP `409 Conflict`.

### 6.4 Rollback Considerations (Forward-Only Flyway)

- Historical migrations `V1`–`V28` remain untouched; `V29`/`V30` are strictly **additive**.
- No existing data or workflow tables are altered destructively (`uq_wf_def_tenant_id` and `uq_wf_ver_tenant_def_id` are non-destructive unique constraints guaranteed valid on existing rows because `tenant_id` is `NOT NULL` and `id` is already `PRIMARY KEY`).
- **Operational Rollback:** Controlled via `flownexus.operations.enabled=false` feature flag (or disabling tenant configs) with zero database schema downtime. Schema cleanup, if ever required before production traffic, uses a forward-only drop migration (`V31+`) dropping `business_operation_*` tables before removing the two helper `UNIQUE` constraints on `workflow_*`.

---

## 7. Deliverable 7 — Test & Verification Strategy

1. **ArchUnit Boundary Tests ([ModuleBoundaryTest.java](file:///E:/Nexora%20v.1/apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java)):**
   - Assert `sharedkernel.operations` has zero imports from `com.flownexus.modules..` or `org.springframework.data.jpa..`.
   - Assert `operationregistry` has zero dependencies on `manufacturing..`, `aiconfigurator..`, `documentintelligence..`, `organization.infrastructure..`.
   - Assert `aiconfigurator` has zero dependencies on `operationregistry.application/domain/infrastructure`.
   - Run full existing ArchUnit suite to verify `CR-02` / `CR-08` / `CR-09` / `CR-10` invariants remain intact.
2. **Unit Tests:**
   - Registry startup fails fast on duplicate `operationCode` across handlers or invalid JSON Schema contracts.
   - `OperationSchemaValidator` rejects missing required properties, type mismatches, non-positive `requestedQty`, invalid SKU characters, and unknown `additionalProperties`.
   - `OperationBindingService` / `OperationConfigService` rejects `MANDATORY -> NONE` approval downgrade, rejects `DRAFT` or `ARCHIVED` workflow binding, and rejects binding `workflow_version_id` from a mismatched `workflow_definition_id`.
   - SHA-256 idempotency verification replays identical payload and raises `409 Conflict` when payload changes under the same `Idempotency-Key`.
3. **H2 Integration Tests (`test` profile):**
   - Discovery (`GET /api/v1/operations/registry`): returns metadata; hides/blocks unregistered codes (`404`).
   - Pilot execution (`POST /api/v1/operations/MFG_INVENTORY_AVAILABILITY_CHECK/execute`):
     - Returns `403`/`409` when disabled for tenant until Org Admin opts in.
     - Enforces `MFG_INVENTORY_READ` (`ROLE_TENANT_EMPLOYEE` denied `403`; Org Admin / custom role with `Organization` scope succeeds `200`).
     - Verifies department-scoped user calling tenant-wide SKU operation cannot bypass `AuthorizationScopeEvaluator` via forged headers/params (`403`).
     - Tests cross-tenant `productId` returns non-disclosing `404`.
     - Tests Finished Good with BOM shortage computes exact component shortages cleanly with **zero** stock mutations or Purchase Requisition side effects (`MfgInventoryLedger.reservedQty` and `prRepo` unchanged!).
     - Verifies `AuditEvent` recorded with `AuditScope.TENANT` and accessible cleanly without `metadataJson`.
     - Tests `SUSPENDED` organization is rejected immediately (`403`/`409`).
4. **PostgreSQL 16.14 Migration & Concurrency Tests (`postgres` profile):**
   - Verify `V29` + `V30` apply cleanly against PostgreSQL 16.14 (`flyway_schema_history` verified).
   - Verify concurrent workflow binding creation (2 threads updating binding for same `(tenant_id, operation_code)`) produces cleanly serialized versions without duplicate `ACTIVE` rows (`uq_biz_op_binding_single_active`).
   - Verify concurrent `Outbox` approval callback delivery invokes consumer dedup (`outbox_consumer_dedup`) with zero double execution.

---

## 8. Deliverable 8 — Risk & Backward Compatibility Report

| Risk ID | Risk Description | Likelihood / Impact | Mitigation Built Into Architecture |
|---|---|---|---|
| **R-01** | **H2 vs. PostgreSQL Migration Divergence** (`CREATE UNIQUE INDEX ... WHERE` fails in H2) | High / Blocker if missed | Separate ANSI `V29` (`db/migration/`) from PostgreSQL partial unique index `V30` (`db/postgresql/`) or use dual-compatible `active_slot_code` constraint + pessimistic config row locking. |
| **R-02** | **Scope Escalation on Department-Only Managers** (`ScopeType.DEPARTMENT` calling org-wide inventory SKUs) | Medium / High Security Risk | `MFG_INVENTORY_AVAILABILITY_CHECK` explicitly requires `ScopeType.ORGANIZATION` (and `MFG_INVENTORY_READ`). Never trust client-supplied `departmentId` parameters on non-departmental tables. |
| **R-03** | **AI Bypass or Privilege Escalation via Workflow Binding** | Low / Critical | AI Configurator only reads `OperationCatalogPort` schemas; has zero DI path to `OperationExecutionService`; `CONF-01`/`AI-WF-DEC-01` keep every AI proposal strictly `PENDING_REVIEW -> APPROVED -> PUBLISHED`; `ApprovalRequirement.MANDATORY` is immutable in code. |
| **R-04** | **Breaking Existing Manufacturing & Workflow APIs** | Low / High Regression Risk | Zero changes to existing endpoints (`/api/workflows/**`, `/api/instances/**`, `/api/v1/manufacturing/**`, `/api/v1/ai/**`), existing `ManufacturingOrderSagaHandler`, or existing tables' active columns. |
| **R-05** | **Cross-Definition Workflow Binding Corruption** | Low / Medium | Composite foreign key `(tenant_id, workflow_definition_id, workflow_version_id)` guarantees pinned version always belongs to the same tenant and parent workflow definition; service verifies `PUBLISHED` status prior to activation. |
| **R-06** | **Unbounded Registry Growth Coupling `workflowdefinition` / `aiconfigurator` to Operations** | Medium / Medium | Strict `sharedkernel.operations` pure SPI + ArchUnit rules in `ModuleBoundaryTest` prevent any compile-time dependency from engines back onto concrete domain handlers. |

### Backward Compatibility Assessment
- **Existing APIs & Sagas:** 100% unchanged; all 121 H2 tests and PostgreSQL concurrency suites remain unaffected.
- **Database Migrations:** `V1`–`V28` remain untouched. Composite helper `UNIQUE` constraints on `workflow_definitions` and `workflow_versions` (`V29`) are strictly non-breaking metadata indexes.
- **Frontend UI:** Existing Manufacturing, Inventory, Workflow Designer, and AI Assistant panels operate identically; optional "Operations Catalog" UI integration follows only after backend pilot approval.

---

## Summary of Pre-Implementation Decisions Requested for Review

1. **Pilot Default Enablement Policy:** Confirm **`DEFAULT_DISABLED`** (opt-in per tenant via `PUT /api/v1/operations/{code}/config`) so non-manufacturing tenants (IT, services, HR) do not see unconfigured manufacturing capabilities by default.
2. **Uniqueness Constraint Pattern for Active Bindings:** Approve **`Pattern A` (`V29` ANSI + `db/postgresql/V30` partial unique index)** matching `V17/V18` & `V21/V22`, or **`Pattern B` (`active_slot_code` ANSI column)** for strict H2 constraint parity as well.
3. **Pilot Authorization Scope:** Approve `ScopeType.ORGANIZATION` + `MFG_INVENTORY_READ` on the initial pilot operation, deferring `ScopeType.LOCATION` until inventory ledgers link directly to `V21` `locations`.
