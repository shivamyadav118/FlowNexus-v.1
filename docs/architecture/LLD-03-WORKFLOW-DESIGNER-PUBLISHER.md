# FlowNexus — LLD-03: Workflow Designer & Publisher

- **Document:** `docs/architecture/LLD-03-WORKFLOW-DESIGNER-PUBLISHER.md`
- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Date:** 2026-12-26
- **Baseline:**
  - `V3__phase3_workflow_definition.sql`, `V4__phase4_workflow_runtime.sql`, `V5__phase5_queues_branches_joins.sql`
  - `WorkflowDefinitionController`, `WorkflowDefinitionService`, `WorkflowRuntimeService`, `ConditionEvaluator`
  - `OrgAdminDashboard.tsx` (currently Create Draft + Archive only)
- **Scope:** Design & LLD only. No Java, TypeScript, or SQL implementation in this task.

---

## 1. Existing Implementation Findings & Reuse Assessment

### 1.1 Verified Reusable Backend Components
| Component | Location | Verified Capability | Reuse in Phase 2 |
|---|---|---|---|
| `WorkflowDefinition` | `modules/workflowdefinition/domain/WorkflowDefinition.java` | `id`, `tenantId`, `organizationId`, `departmentId`, `name`, `description`, `status` (`DRAFT`, `PUBLISHED`, `ARCHIVED`), `currentPublishedVersionId`, `createdBy`, `createdAt`, `updatedAt` | Reuse as root entity; extend with optional `category` column via `V19` |
| `WorkflowVersion` | `modules/workflowdefinition/domain/WorkflowVersion.java` | Immutable once `PUBLISHED`; `versionNumber`, `definitionJson`, `publishedAt`, `publishedBy` | Reuse versioned snapshot model & `createNewDraftFromPublished` |
| `WorkflowPhase` | `modules/workflowdefinition/domain/WorkflowPhase.java` | `phaseOrder`, `nodeType` (`START`, `FORM`, `HUMAN_TASK`, `APPROVAL`, `CONDITION`, `PARALLEL_SPLIT`, `JOIN`, `END`), `name`, `configJson`, `targetDepartmentId`, `targetRoleCode` | Reuse; add `description`, `optionalStage`, `approvalRule` (or structured `configJson`) + update/delete/reorder |
| `WorkflowCondition` | `modules/workflowdefinition/domain/WorkflowCondition.java` | `phaseId`, `expression`, `truePhaseId`, `falsePhaseId` | Reuse; add update/delete/list-by-version |
| `WorkflowFormField` | `modules/workflowdefinition/domain/WorkflowFormField.java` | `fieldKey`, `fieldType`, `label`, `helpText`, `required`, `validationJson`, `optionsJson`, `defaultValue`, `fieldOrder` | Reuse; widen `FieldType` + add `visibilityJson` via `V19` |
| `ConditionEvaluator` | `modules/workflowruntime/application/ConditionEvaluator.java` | Safe regex parser `<fieldKey> <op> <literal>` (`>=`, `<=`, `!=`, `==`, `>`, `<`) | Reuse directly; UI Condition Editor generates this exact safe syntax |
| `WorkflowRuntimeService` | `modules/workflowruntime/application/WorkflowRuntimeService.java` | Version pinning on submit, `PARALLEL_SPLIT` + `ALL` join, `CONDITION` branching, `HUMAN_TASK`/`APPROVAL` role queues | Reuse; extend `JOIN` handling for `ANY_ONE` parallel completion rule |

### 1.2 Verified Missing Functionality & Gaps
1. **Frontend Workflow Designer UI:** `OrgAdminDashboard.tsx` only has a 3-field `Create Draft` form (`name`, `description`, `departmentId`) and an `Archive` button. There is **no UI** for stages, routing, conditions, parallel approvals, form fields, preview, validation summary, version history, or publishing.
2. **Backend CRUD Completeness:** `WorkflowDefinitionService` has `addPhase`, `addCondition`, `addFormField` only — **missing** `updatePhase`, `deletePhase`, `reorderPhases`, `updateCondition`, `deleteCondition`, `listConditionsForVersion`, `updateFormField`, `deleteFormField`, `reorderFormFields`, and `validateWorkflow` (dry-run preview).
3. **Security Gap in `WorkflowDefinitionService`:** `addPhase`, `addCondition`, and `addFormField` currently do **not** call `requireDefinitionManageAccess(...)` and `WorkflowDefinitionController` only checks `@PreAuthorize("hasAuthority('SCOPE_TENANT')")`.
4. **Validation Gaps in `validateAndPublish`:** Currently only checks `!phases.isEmpty()` and `hasEnd`. Does not validate `START → END` reachability, orphan/unreachable nodes, `CONDITION` target phase validity, `PARALLEL_SPLIT`/`JOIN` pairing, active `targetDepartmentId` ownership, or valid `targetRoleCode`.
5. **Form Field Types & Visibility:** `FieldType` / `chk_wf_field_type` lacks `textarea` and `multi_select`, and `workflow_form_fields` lacks `visibility_json`.
6. **Parallel `ANY_ONE` Rule:** `WorkflowRuntimeService` currently supports `ALL` join only; `ANY_ONE` completion requires runtime support (cancelling sibling open tasks on first approval).
7. **Audit Coverage:** `WorkflowDefinitionService` does not emit `AuditService.recordTenantEvent` on draft create, edit, publish, archive, or new version creation.

---

## 2. Backend Architecture & Data Model

### 2.1 Forward-Only Flyway Migration (`V19__workflow_designer_enhancements.sql` — Proposed)
Never modify `V1`–`V18`. Proposed `V19`:
- `ALTER TABLE workflow_definitions ADD COLUMN category VARCHAR(100);`
- `ALTER TABLE workflow_phases ADD COLUMN description TEXT;`
- `ALTER TABLE workflow_phases ADD COLUMN optional_stage BOOLEAN NOT NULL DEFAULT FALSE;`
- `ALTER TABLE workflow_phases ADD COLUMN approval_rule VARCHAR(32) NOT NULL DEFAULT 'ALL';` (`CHECK (approval_rule IN ('ALL','ANY_ONE'))`)
- `ALTER TABLE workflow_form_fields ADD COLUMN visibility_json TEXT;`
- `ALTER TABLE workflow_form_fields DROP CONSTRAINT chk_wf_field_type;`
- `ALTER TABLE workflow_form_fields ADD CONSTRAINT chk_wf_field_type CHECK (field_type IN ('text','number','amount','date','dropdown','multi_select','textarea','file_upload'));`

### 2.2 Graph & Publish Validation Rules (`WorkflowGraphValidator`)
When `POST /api/workflows/{id}/validate` or `POST /api/workflows/{id}/publish` is called:
1. Draft version must exist (`WorkflowVersionStatus.DRAFT`); `ARCHIVED` definitions cannot be published.
2. Must have at least one `START` node (or first phase) and at least one `END` node.
3. **Reachability:** BFS/DFS from the entry phase (following sequential order, `CONDITION.truePhaseId`/`falsePhaseId`, and `PARALLEL_SPLIT` branches) must reach `END`.
4. **Unreachable Phases:** Flag any phase not reachable from entry as a validation error (`UNREACHABLE_PHASE`).
5. **Condition Integrity:** Every `CONDITION` node must have at least one `WorkflowCondition` with valid syntax (verified via `ConditionEvaluator.validateSyntax(expression)`) and `truePhaseId` / `falsePhaseId` belonging to the **same** `workflowVersionId`. Flag missing/invalid/self-looping conditions.
6. **Parallel Split/Join Pairing:** Every `PARALLEL_SPLIT` must have a matching `JOIN` after it, at least 2 branch phases, and a valid `approvalRule` (`ALL` or `ANY_ONE`).
7. **Department & Role Integrity:** Every `HUMAN_TASK` and `APPROVAL` phase must specify an **ACTIVE** `targetDepartmentId` belonging to `tenantId` (no cross-tenant IDs, no archived departments) and a valid `targetRoleCode` in `tenantId` (validated via `IdentityUserService.findTenantRoleByCode`).
8. **Form Field Keys:** Unique `fieldKey` per version (`[a-zA-Z0-9_.-]+`), valid `fieldType`, non-empty `optionsJson` for `dropdown` / `multi_select`, and valid `visibilityJson` (`{ "fieldKey": "...", "operator": "==|!=|>|<", "value": "..." }`).

### 2.3 Versioning & Immutability
- `WorkflowVersion.status == PUBLISHED` is strictly immutable. Any `add/update/delete/reorder` on phases, conditions, or form fields must assert `version.getStatus() == WorkflowVersionStatus.DRAFT` (returning `409 Conflict` otherwise).
- Editing a `PUBLISHED` workflow requires calling `POST /api/workflows/{id}/new-draft` to create `versionNumber + 1` in `DRAFT` (copying phases, conditions, and form fields from the latest published version so admins edit incrementally instead of starting from scratch!).
- Existing `WorkflowInstance` rows remain pinned to their `workflowVersionId`. Publishing `v2` never alters running `v1` instances.

---

## 3. Security, Authorization & Audit

### 3.1 Deny-by-Default Authorization
| Operation | Required Authority |
|---|---|
| List / Read Workflow Definitions & Versions | `SCOPE_TENANT` (tenant-scoped; `ORG_ADMIN` sees all, others see published or own/dept-scoped) |
| Create Draft | `SCOPE_TENANT` + (`ROLE_TENANT_ORG_ADMIN` or `WORKFLOW_DESIGNER_MANAGE` or `ROLE_TENANT_DEPT_MANAGER` scoped to `departmentId`) |
| Edit Draft, Manage Phases/Conditions/Fields, Validate, Publish, New Draft, Archive | `SCOPE_TENANT` + (`ROLE_TENANT_ORG_ADMIN` or `AuthorizationEvaluator` check on owning department / creator) — **enforced inside `WorkflowDefinitionService` on every single mutation, including phase/condition/field endpoints** |

### 3.2 Audit Events (`AuditService.recordTenantEvent`)
Every definition mutation must record a tenant audit event with `actorId`, `actorRole`, `entityType = "WorkflowDefinition"`, `entityId`, `source = "WORKFLOW_DESIGNER_API"`:
- `WORKFLOW_DRAFT_CREATED`
- `WORKFLOW_DRAFT_UPDATED`
- `WORKFLOW_PHASE_MODIFIED` (add/update/delete/reorder)
- `WORKFLOW_VALIDATED`
- `WORKFLOW_PUBLISHED` (reason includes `versionNumber`)
- `WORKFLOW_NEW_VERSION_CREATED`
- `WORKFLOW_ARCHIVED`

### 3.3 AI Safety Guardrail (Future Readiness)
If AI-assisted workflow generation is added in a future phase, AI output may only populate an **unpublished `DRAFT` proposal** and must **never** auto-publish, bypass `WorkflowGraphValidator`, or grant/modify RBAC roles or permissions without explicit human Org Admin authorization.

---

## 4. Reference Scenarios (Zero Hardcoding)

### 4.1 Manufacturing — Material Shortage Request
Configured dynamically by an Org Admin using their own departments (`Stores`, `Purchase`, `Finance`, `Management`) and custom/system roles:
1. **`FORM` (Submission):** Fields `material_name` (`text`, required), `requested_qty` (`number`, required), `stock_available` (`dropdown`: `YES`/`NO`, required), `estimated_budget` (`amount`, required), `attachment` (`file_upload`, optional).
2. **`HUMAN_TASK` (Stores Stock Check):** `targetDepartment = Stores`, `targetRole = ROLE_TENANT_EMPLOYEE`.
3. **`CONDITION` (Stock Check):** `stock_available == "NO"` → `truePhase = Purchase Procurement`, `falsePhase = END`.
4. **`HUMAN_TASK` (Purchase Procurement):** `targetDepartment = Purchase`, `targetRole = ROLE_TENANT_DEPT_MANAGER`.
5. **`APPROVAL` (Finance Budget Review):** `targetDepartment = Finance`, `targetRole = FINANCE_APPROVER`.
6. **`CONDITION` (High-Value Management Gate):** `estimated_budget >= 50000` → `truePhase = Management Approval`, `falsePhase = Stores Receipt`.
7. **`APPROVAL` (Management Approval — optional/conditional):** `targetDepartment = Management`, `targetRole = ROLE_TENANT_ORG_ADMIN`.
8. **`HUMAN_TASK` (Stores Receipt Confirmation):** `targetDepartment = Stores`, `targetRole = ROLE_TENANT_EMPLOYEE` → `END` (triggers requester completion notification).

### 4.2 IT Company — Production Access & Deployment Approval
Using the exact same Designer with zero code changes:
- Departments: `Engineering`, `DevOps`, `Security`, `Finance`.
- Form fields: `service_name` (`text`), `environment` (`dropdown`: `STAGING`/`PROD`), `change_ticket` (`text`), `cloud_cost_delta` (`amount`).
- Stages: `Engineering Peer Review` (`APPROVAL`) → `CONDITION` (`environment == "PROD"`) → `PARALLEL_SPLIT` (`ALL` rule: `DevOps Readiness` + `Security Review`) → `JOIN` → `END`.
