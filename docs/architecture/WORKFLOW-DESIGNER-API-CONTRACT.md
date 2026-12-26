# FlowNexus — Workflow Designer & Publisher API Contract

- **Document:** `docs/architecture/WORKFLOW-DESIGNER-API-CONTRACT.md`
- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Base Path:** `/api/workflows`
- **Authentication:** `Bearer <tenant-jwt>` (`SCOPE_TENANT`; `tenantId` & `organizationId` derived exclusively from `AuthenticatedPrincipal`)

---

## 1. Existing Endpoints (Reused)
- `POST /api/workflows` — Create draft (`name`, `description`, `departmentId`, proposed optional `category`). Returns `201 Created`.
- `GET /api/workflows?status={DRAFT|PUBLISHED|ARCHIVED}` — List tenant workflows.
- `GET /api/workflows/{id}` — Get workflow definition.
- `PUT /api/workflows/{id}/draft` — Update draft metadata (`name`, `description`, `departmentId`, `category`).
- `GET /api/workflows/{id}/versions` — List all versions (`v1`, `v2`, ...).
- `GET /api/workflows/{id}/versions/{versionId}` — Get specific version.
- `POST /api/workflows/{id}/new-draft` — Clone latest `PUBLISHED` version into a new `DRAFT` version (`versionNumber + 1`).
- `POST /api/workflows/{id}/publish` — Validate graph and freeze `DRAFT` version as `PUBLISHED`.
- `POST /api/workflows/{id}/archive` — Archive workflow definition (`ARCHIVED`).
- `GET /api/workflows/{id}/versions/{versionId}/phases` — List ordered phases.
- `POST /api/workflows/{id}/versions/{versionId}/phases` — Add phase to `DRAFT` version.
- `POST /api/workflows/{id}/versions/{versionId}/conditions` — Add condition to `DRAFT` version.
- `GET /api/workflows/{id}/versions/{versionId}/fields` — List ordered form fields.
- `POST /api/workflows/{id}/versions/{versionId}/fields` — Add form field to `DRAFT` version.

---

## 2. Proposed New & Enhanced Endpoints (Phase 2)

### 2.1 Version-Scoped Conditions Read & CRUD
- **`GET /api/workflows/{id}/versions/{versionId}/conditions`**
  - Returns `List<WorkflowConditionResponse>` for the given `versionId`.
- **`PUT /api/workflows/{id}/versions/{versionId}/conditions/{conditionId}`**
  - Body: `{ "expression": "estimated_budget >= 50000", "truePhaseId": "<uuid>", "falsePhaseId": "<uuid>" }`
  - Rejects with `409 Conflict` if version is `PUBLISHED`.
- **`DELETE /api/workflows/{id}/versions/{versionId}/conditions/{conditionId}`**
  - Returns `204 No Content`.

### 2.2 Phase Update, Delete & Reorder
- **`PUT /api/workflows/{id}/versions/{versionId}/phases/{phaseId}`**
  - Body:
    ```json
    {
      "phaseOrder": 2,
      "nodeType": "APPROVAL",
      "name": "Finance Budget Approval",
      "description": "Verify departmental budget availability",
      "optionalStage": false,
      "approvalRule": "ALL",
      "targetDepartmentId": "<uuid>",
      "targetRoleCode": "FINANCE_APPROVER",
      "configJson": "{}"
    }
    ```
  - Validates `targetDepartmentId` is `ACTIVE` in `tenantId` (`400`/`404`/`409` otherwise) and `targetRoleCode` exists in `tenantId`.
- **`DELETE /api/workflows/{id}/versions/{versionId}/phases/{phaseId}`**
  - Deletes phase (and dependent conditions/fields in `DRAFT`); returns `204 No Content`.
- **`PUT /api/workflows/{id}/versions/{versionId}/phases/reorder`**
  - Body: `{ "orderedPhaseIds": ["<uuid-1>", "<uuid-2>", "..."] }`
  - Atomically updates `phaseOrder` (`1..N`) in `DRAFT` version.

### 2.3 Form Field Update, Delete & Reorder
- **`PUT /api/workflows/{id}/versions/{versionId}/fields/{fieldId}`**
  - Body:
    ```json
    {
      "phaseId": "<uuid>",
      "fieldKey": "estimated_budget",
      "fieldType": "amount",
      "label": "Estimated Budget",
      "helpText": "Total procurement cost",
      "required": true,
      "validationJson": "{\"min\":1}",
      "optionsJson": null,
      "visibilityJson": "{\"fieldKey\":\"stock_available\",\"operator\":\"==\",\"value\":\"NO\"}",
      "defaultValue": null,
      "fieldOrder": 3
    }
    ```
- **`DELETE /api/workflows/{id}/versions/{versionId}/fields/{fieldId}`** → `204 No Content`
- **`PUT /api/workflows/{id}/versions/{versionId}/fields/reorder`** → `{ "orderedFieldIds": [...] }`

### 2.4 Dry-Run Validation & Preview
- **`POST /api/workflows/{id}/versions/{versionId}/validate`**
  - Runs `WorkflowGraphValidator` without publishing.
  - Response (`200 OK`):
    ```json
    {
      "valid": false,
      "errors": [
        { "code": "UNREACHABLE_PHASE", "phaseId": "<uuid>", "message": "Phase 'Management Approval' is not reachable from START." }
      ],
      "warnings": []
    }
    ```

---

## 3. Standard Error Mapping
| HTTP Status | Condition |
|---|---|
| `400 Bad Request` | Invalid `fieldType`, invalid `ConditionEvaluator` syntax, blank name, invalid `targetRoleCode` |
| `403 Forbidden` | Caller lacks `ROLE_TENANT_ORG_ADMIN` / scoped manager / creator authority |
| `404 Not Found` | `definitionId`, `versionId`, `phaseId`, or `targetDepartmentId` not found in caller's `tenantId` (non-disclosing cross-tenant) |
| `409 Conflict` | Mutating a `PUBLISHED` or `ARCHIVED` version/definition; publishing an invalid graph; referencing an `ARCHIVED` department |
