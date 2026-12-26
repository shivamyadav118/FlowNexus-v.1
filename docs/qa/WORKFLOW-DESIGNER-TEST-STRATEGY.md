# FlowNexus — Workflow Designer & Publisher Test Strategy

- **Document:** `docs/qa/WORKFLOW-DESIGNER-TEST-STRATEGY.md`
- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`

---

## 1. Backend Unit & Integration Tests (`apps/api/src/test`)

1. **`WorkflowGraphValidatorTest` (Unit)**:
   - Reject empty phases, missing `END`, unreachable/orphan phases, `CONDITION` pointing to non-existent/cross-version phase, invalid condition syntax, `PARALLEL_SPLIT` without matching `JOIN`, and `ARCHIVED` target department.
   - Accept valid linear, conditional, and parallel (`ALL` / `ANY_ONE`) graphs.
2. **`WorkflowDesignerSecurityAndIsolationTest` (Spring Boot Integration)**:
   - Cross-tenant `GET/PUT/POST/DELETE` on `definitionId`, `versionId`, `phaseId`, `conditionId`, `fieldId` returns `404`/`403` (never leaks data).
   - Unauthorized regular `ROLE_TENANT_EMPLOYEE` cannot `addPhase`, `updatePhase`, `addCondition`, `addFormField`, `validate`, or `publish` another user's draft (`403 Forbidden`).
   - Mutating a `PUBLISHED` version returns `409 Conflict`.
   - Verify `AuditEvent` records created for every mutation (`WORKFLOW_DRAFT_CREATED`, `WORKFLOW_PUBLISHED`, `WORKFLOW_ARCHIVED`, etc.).
3. **`PostgresV19WorkflowMigrationTest` (PostgreSQL 16.14)**:
   - Verify forward-only `V19` applies cleanly on top of `V18` and `chk_wf_field_type` accepts `textarea` and `multi_select` while rejecting unknown types.
4. **`ManufacturingAndItScenarioIntegrationTest`**:
   - Author & publish the **Manufacturing Material Shortage** workflow (`Stores → Condition → Purchase → Finance → Condition(budget >= 50000) → Management → Stores → END`) dynamically via API; execute both `stock_available=YES` and `stock_available=NO, estimated_budget=75000` runs end-to-end.
   - Author & publish an **IT Production Deployment** workflow (`Engineering → Condition(PROD) → Parallel(DevOps + Security, ALL/ANY_ONE) → END`) dynamically.
   - Verify running `v1` instances stay pinned to `v1` after `v2` is published.
   - Verify `new-draft` deep-copy clones all phases, conditions (`phaseId`, `truePhaseId`, `falsePhaseId` remapped), and form fields (`phaseId` remapped) (`WF-DEC-03`).
   - Verify `ANY_ONE` parallel approval cancels sibling open tasks on first approval and rejects immediately on rejection (`WF-DEC-02`).
   - Verify `file_upload` attachment upload & signed-URL download integration via `AttachmentController`.
5. **`ModuleBoundaryTest`**:
   - Confirm zero new cross-module `.infrastructure` violations.

## 2. Frontend & Chrome E2E Verification
- `tsc && vite build` passes with zero errors.
- Real Chrome E2E test:
  - Org Admin creates `Material Shortage Request`, adds all stages, conditions, and form fields in the UI, runs `Validate` (0 errors), clicks `Publish`.
  - Employee logs in, starts `Material Shortage Request` with dynamic form, submits.
  - Dept Managers/Employees in `Stores` → `Purchase` → `Finance` → `Stores` claim and approve tasks in order until `COMPLETED`, verifying execution history and audit logs.
