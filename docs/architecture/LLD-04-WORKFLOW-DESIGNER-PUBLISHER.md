# FlowNexus — LLD-04: Workflow Designer & Publisher

- **Document:** `docs/architecture/LLD-04-WORKFLOW-DESIGNER-PUBLISHER.md`
- **Status:** `APPROVED FOR IMPLEMENTATION (WF-DEC-01, WF-DEC-02, WF-DEC-03 APPROVED)`
- **Date:** 2026-12-26
- **LLD Numbering:**
  - `LLD-01`: Authentication, Identity & Authorization
  - `LLD-02`: Designation Management
  - `LLD-03`: Organization Structure (`docs/lld/LLD-03-Organization-Structure/`)
  - `LLD-04`: Workflow Designer & Publisher *(this document)*

---

## 1. Existing Implementation Findings & Reuse Assessment

### 1.1 Verified Reusable Backend Components
- `WorkflowDefinition` (`modules/workflowdefinition/domain`): `id`, `tenantId`, `organizationId`, `departmentId`, `name`, `description`, `status` (`DRAFT`, `PUBLISHED`, `ARCHIVED`), `currentPublishedVersionId`, `createdBy`, `createdAt`, `updatedAt`.
- `WorkflowVersion`: `versionNumber`, `status` (`DRAFT`, `PUBLISHED`), `definitionJson`, `publishedAt`, `publishedBy`.
- `WorkflowPhase`: `phaseOrder`, `nodeType` (`START`, `FORM`, `HUMAN_TASK`, `APPROVAL`, `CONDITION`, `PARALLEL_SPLIT`, `JOIN`, `END`), `name`, `configJson`, `targetDepartmentId`, `targetRoleCode`.
- `WorkflowCondition`: `phaseId`, `expression`, `truePhaseId`, `falsePhaseId`.
- `WorkflowFormField`: `fieldKey`, `fieldType`, `label`, `helpText`, `required`, `validationJson`, `optionsJson`, `defaultValue`, `fieldOrder`.
- `ConditionEvaluator` (`modules/workflowruntime/application`): Safe `<fieldKey> <op> <literal>` evaluator (`>=`, `<=`, `!=`, `==`, `>`, `<`).
- `WorkflowRuntimeService`: Version pinning on submit, `PARALLEL_SPLIT` + `ALL` join, `CONDITION` branching, `HUMAN_TASK`/`APPROVAL` role queues.
- `AttachmentService` & `AttachmentController` (`modules/attachments`): Signed-URL upload/download & malware scan gate.

### 1.2 Verified Missing Functionality (Addressed by LLD-04)
1. **Frontend Workflow Designer UI:** `OrgAdminDashboard.tsx` only has `Create Draft` + `Archive`.
2. **Backend CRUD & Reordering:** Missing `update/delete/reorder` for phases & form fields, `update/delete` for conditions, and `GET .../conditions` by version.
3. **Workflow Graph Validation & Dry-Run API:** `validateAndPublish` only checks `!phases.isEmpty()` and `hasEnd`; missing `POST .../validate` dry-run and full DAG/department/role/condition/parallel validation.
4. **Authorization & Audit Gaps:** `addPhase`, `addCondition`, `addFormField` lack `requireDefinitionManageAccess(...)`; `WorkflowDefinitionService` emits no `AuditService` events; authoring capabilities (`create`, `edit`, `validate`, `publish`, `archive`) need independent permission enforcement.
5. **Published-Version Deep-Copy & Reference Remapping (`WF-DEC-03` — APPROVED):** `createNewDraftFromPublished` currently creates an empty `WorkflowVersion` without cloning phases, conditions, or form fields.
6. **`ANY_ONE` Parallel Approval Runtime (`WF-DEC-02` — APPROVED):** `WorkflowRuntimeService` currently supports `ALL` join only.
7. **Form Field Types & Attachment Integration:** `FieldType` lacks `textarea` and `multi_select`; `workflow_form_fields` lacks `visibility_json`; `EmployeeDashboard` does not yet wire `AttachmentController` for `file_upload` fields.

---

## 2. Backend Implementation Breakdown (`apps/api`)

1. **`WorkflowGraphValidator` (new domain/application service in `workflowdefinition`):**
   - Validates: entry-to-`END` reachability, zero unreachable/orphan phases, `CONDITION` syntax (via `ConditionEvaluator` syntax check) & same-version `truePhaseId`/`falsePhaseId` targets, `PARALLEL_SPLIT`/`JOIN` pairing & `approvalRule` (`ALL` | `ANY_ONE`), `ACTIVE` tenant-owned `targetDepartmentId`, valid tenant `targetRoleCode`, unique `fieldKey`, non-empty `optionsJson` for `dropdown`/`multi_select`, and valid `visibilityJson`.
2. **`WorkflowDefinitionService` Enhancements:**
   - Add `updatePhase`, `deletePhase`, `reorderPhases`, `listConditionsForVersion`, `updateCondition`, `deleteCondition`, `updateFormField`, `deleteFormField`, `reorderFormFields`, and `validateDraft(tenantId, definitionId, versionId, actor)`.
   - **Deep-Copy & Reference Remapping (`WF-DEC-03` — APPROVED):** On `createNewDraftFromPublished`:
     - Clone every `WorkflowPhase` into `newDraftVersion` while building `Map<UUID, UUID> oldToNewPhaseId`.
     - Clone every `WorkflowCondition`, remapping `phaseId`, `truePhaseId`, and `falsePhaseId` via `oldToNewPhaseId`.
     - Clone every `WorkflowFormField`, remapping `phaseId` via `oldToNewPhaseId`.
   - Enforce `requireDefinitionManageAccess(...)` + separated capability checks (`create`, `edit`, `validate`, `publish`, `archive`) on **every** mutation.
   - Emit `AuditService.recordTenantEvent` on every definition/phase/condition/field/publish/archive mutation.
3. **`WorkflowRuntimeService` `ANY_ONE` Parallel Join (`WF-DEC-02` — APPROVED):**
   - Read `approvalRule` (`ALL` default, or `ANY_ONE`) on the `PARALLEL_SPLIT`/`JOIN` phase.
   - On `approveTask`: if `ANY_ONE`, mark the branch approved, cancel all sibling `QUEUED`/`CLAIMED` tasks for that `splitPhaseId`/`joinPhaseId` (recording `WorkflowInstanceHistory`), complete sibling `SlaTracker`s, and immediately advance to the phase after `JOIN`.
   - On `rejectTask`: immediate instance rejection matching `ALL` (`WF-DEC-02` preserved).
4. **Attachment Integration:**
   - `EmployeeDashboard` `Start Workflow` & `My Drafts` upload files via `AttachmentController` (`POST /api/attachments/upload`) and store returned `attachmentId` metadata in `formDataJson` for `file_upload` fields; approvers download via signed URLs (`GET /api/attachments/{id}/download-url`).

---

## 3. Frontend Implementation Breakdown (`apps/web`)
- New folder `apps/web/src/components/workflow-designer/`:
  - `WorkflowListView.tsx`, `CreateWorkflowModal.tsx`, `WorkflowDesignerWorkspace.tsx` (Basic Info, Stage Builder & Reorder, Dept/Role Routing, Conditional Routing Editor, Parallel Approval Config, Dynamic Form Builder with `visibilityJson`, Workflow Preview, Validation Summary, Publish Confirmation, Version History).
- Update `EmployeeDashboard.tsx`: render `textarea`, `multi_select`, `file_upload` (`AttachmentController`), and conditional field visibility.

---

## 4. Authorization & Audit Matrix

| Capability | Permission / Role Enforcement | Audit Action |
|---|---|---|
| List / View Workflows | `SCOPE_TENANT` (tenant-scoped; non-admins see `PUBLISHED` + own/dept-scoped drafts) | — |
| Create Draft | `SCOPE_TENANT` + (`ROLE_TENANT_ORG_ADMIN` or explicit `WORKFLOW_DRAFT_CREATE` with appropriate scope; `WF-DEC-01` **APPROVED Option A** — regular employees do **not** receive draft-creation permission by default) | `WORKFLOW_DRAFT_CREATED` |
| Edit Draft / Phases / Conditions / Fields | `SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN` or `WORKFLOW_DRAFT_EDIT` (scoped to dept/creator) | `WORKFLOW_DRAFT_UPDATED`, `WORKFLOW_PHASE_MODIFIED` |
| Validate Draft | `SCOPE_TENANT` + `WORKFLOW_VALIDATE` or `WORKFLOW_DRAFT_EDIT` / `ORG_ADMIN` | `WORKFLOW_VALIDATED` |
| Publish Version | `SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN` or `WORKFLOW_PUBLISH` (scoped) | `WORKFLOW_PUBLISHED` |
| New Draft (Deep Copy) | `SCOPE_TENANT` + `WORKFLOW_DRAFT_CREATE` / `ORG_ADMIN` | `WORKFLOW_NEW_VERSION_CREATED` |
| Archive Workflow | `SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN` or `WORKFLOW_ARCHIVE` (scoped) | `WORKFLOW_ARCHIVED` |

---

## 5. Coordinated Database Migration Plan (With LLD-03)

- **Applied Migrations `V1`–`V18`:** Strictly untouched.
- **Canonical Forward-Only Sequence (No Collisions, No Renumbering After Execution):**
  1. **`V19__workflow_designer_enhancements.sql`** (`db/migration`, H2 + PostgreSQL) — `LLD-04` (Phase 2A)
  2. **`V20__organization_structure.sql`** (`db/migration`, H2 + PostgreSQL) — `LLD-03` (Phase 4)
  3. **`V21__organization_structure_pg_constraints.sql`** (`db/postgresql`) — `LLD-03` (Phase 4)
- **`V19__workflow_designer_enhancements.sql` Proposed DDL:**
  - `workflow_definitions.category VARCHAR(100)`
  - `workflow_phases.description TEXT`, `optional_stage BOOLEAN NOT NULL DEFAULT FALSE`, `approval_rule VARCHAR(32) NOT NULL DEFAULT 'ALL'` (`CHECK (approval_rule IN ('ALL','ANY_ONE'))`)
  - `workflow_form_fields.visibility_json TEXT`, widen `chk_wf_field_type` to `('text','number','amount','date','dropdown','multi_select','textarea','file_upload')`.
