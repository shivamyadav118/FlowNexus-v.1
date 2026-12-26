# FlowNexus — Final Phase 2 Design Readiness Report (LLD-04)

- **Document:** `docs/qa/FLOWNEXUS-PHASE2-DESIGN-READINESS-REPORT.md`
- **Status:** `READY FOR PHASE 2A IMPLEMENTATION (AWAITING PO GO-AHEAD)`
- **Date:** 2026-12-26
- **LLD Assignment:** `LLD-03` = Organization Structure | **`LLD-04` = Workflow Designer & Publisher**

---

## 1. Approved Product Owner Decision Register

| Decision ID | Topic | Status | Approved Rule |
|---|---|---|---|
| **`WF-DEC-01`** | Workflow Draft Creation Authority | **APPROVED (Option A)** | `ROLE_TENANT_ORG_ADMIN` and explicitly authorized tenant users granted `WORKFLOW_DRAFT_CREATE` with appropriate scope may create workflow drafts. Regular tenant employees do **not** receive draft-creation permission by default. Create, edit, validate, publish, and archive remain separate permissions. |
| **`WF-DEC-02`** | `ANY_ONE` Parallel Approval & Rejection | **APPROVED** | First approval in an `ANY_ONE` parallel stage completes the stage and atomically cancels sibling open tasks; first rejection rejects the workflow instance immediately. |
| **`WF-DEC-03`** | Published Version Deep-Copy & Remapping | **APPROVED** | `POST /api/workflows/{id}/new-draft` clones all phases, conditions (`phaseId`, `truePhaseId`, `falsePhaseId` remapped via `oldToNewPhaseId`), and form fields (`phaseId` remapped). |
| **`LLD-03`** | Organization Structure | **PRESERVED** | Business Units, Branches, Locations, Transfers remain `LLD-03` (`OS-DEC-01`–`OS-DEC-09` unchanged). |
| **`LLD-04`** | Workflow Designer & Publisher | **APPROVED** | `LLD-04` governs Phase 2 Workflow Designer & Publisher (`PO-DEC-01`–`PO-DEC-05` unchanged). |

---

## 2. Final Coordinated Flyway Migration Plan
- **`V1`–`V18`:** Applied and strictly untouched.
- **Canonical Forward-Only Sequence (No Collisions, No Renumbering After Execution):**
  1. **`V19__workflow_designer_enhancements.sql`** (`db/migration`, H2 + PostgreSQL) — **LLD-04 Phase 2A** (`category`, `description`, `optional_stage`, `approval_rule`, `visibility_json`, widened `chk_wf_field_type` + seeded workflow authoring permissions if added via migration/seed).
  2. **`V20__organization_structure.sql`** (`db/migration`, H2 + PostgreSQL) — **LLD-03 Phase 4** (`business_units`, `branches`, `locations`, `department_locations`, `team_locations`, `departments` extensions).
  3. **`V21__organization_structure_pg_constraints.sql`** (`db/postgresql`) — **LLD-03 Phase 4** (PostgreSQL-specific constraints).

---

## 3. Final Implementation Readiness Checklist

| # | Readiness Area | Design Reference | Status |
|---|---|---|---|
| 1 | Backend API contracts | `WORKFLOW-DESIGNER-API-CONTRACT.md` | **READY** |
| 2 | `WorkflowGraphValidator` design | `LLD-04` §2.2 | **READY** |
| 3 | Phase, Condition & Form Field CRUD + ordering | `LLD-04` §2, API Contract §2 | **READY** |
| 4 | Authorization enforcement (`WF-DEC-01` Option A, separated perms) | `LLD-04` §4 | **READY** |
| 5 | Audit event coverage (`AuditService.recordTenantEvent`) | `LLD-04` §4 | **READY** |
| 6 | Deep-copy & UUID remapping (`WF-DEC-03`) | `LLD-04` §2 | **READY** |
| 7 | `ANY_ONE` parallel runtime behavior (`WF-DEC-02`) | `LLD-04` §2 | **READY** |
| 8 | Frontend Designer specification (12 sections) | `WORKFLOW-DESIGNER-UI-SPECIFICATION.md` | **READY** |
| 9 | Attachment integration (`AttachmentController` + `file_upload`) | `LLD-04` §2, UI Spec §2 | **READY** |
| 10 | Unit, integration, security & Chrome E2E test coverage | `WORKFLOW-DESIGNER-TEST-STRATEGY.md` | **READY** |

---

## 4. Implementation Dependency Sequence
1. **Phase 2A (Backend & `V19`):** `V19__workflow_designer_enhancements.sql`, separated workflow permissions (`WORKFLOW_DRAFT_CREATE`, `WORKFLOW_DRAFT_EDIT`, `WORKFLOW_VALIDATE`, `WORKFLOW_PUBLISH`, `WORKFLOW_ARCHIVE`), `WorkflowGraphValidator`, `WorkflowDefinitionService` CRUD/security/audit/deep-copy, `WorkflowRuntimeService` `ANY_ONE` join, and backend/PostgreSQL/ArchUnit tests.
2. **Phase 2B (Frontend Designer UI):** `WorkflowListView`, `CreateWorkflowModal`, `WorkflowDesignerWorkspace` (Basic Info, Stage Builder, Dept/Role Routing, Condition Editor, Parallel Config, Form Builder, Preview, Validation Summary, Publish Confirmation, Version History).
3. **Phase 2C (Runtime Form & Chrome E2E):** `EmployeeDashboard` dynamic form renderer (`textarea`, `multi_select`, `file_upload` via `AttachmentController`, conditional visibility) + full Chrome E2E verification of Apex Electricals reference workflows.

---

## 5. Remaining Risks & Blockers
- **Technical Risks:**
  1. Updating existing `Phase3WorkflowDefinitionTest` / `Phase4WorkflowRuntimeTest` if any test relies on a regular `ROLE_TENANT_EMPLOYEE` creating a draft without `WORKFLOW_DRAFT_CREATE` (`WF-DEC-01` Option A).
  2. Deep-copy `truePhaseId`/`falsePhaseId` remapping edge cases if a condition targets `END` or self-references.
- **Blockers for Phase 2A:** **None** (all `WF-DEC-01`–`WF-DEC-03` decisions are now `APPROVED`). Awaiting explicit Product Owner instruction to begin coding Phase 2A.

---

## 6. Explicit Phase 2A Readiness Status
**`PHASE 2A READY FOR IMPLEMENTATION — STOPPED FOR PRODUCT OWNER GO-AHEAD`**
