# LLD-03 — Risks & Open Questions

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`

---

## 1. Technical Risks

| ID | Risk | Severity | Mitigation |
|---|---|---|---|
| **R-01** | **Legacy `V2` FK gaps:** `teams.department_id`, `membership_history.department_id/team_id`, and `invitations.department_id/team_id` were single-column FKs in `V2`. | Medium | `V19` adds composite `(tenant_id, ...)` FKs after pre-checking existing rows; `V1–V18` remain untouched. |
| **R-02** | **Existing `tenant_user_role_scopes` orphan check:** Adding composite FKs for `business_unit_id`, `branch_id`, `location_id` in `V19` would fail if any existing DB has non-null placeholder UUIDs in those columns. | Medium | Audit `tenant_user_role_scopes` before `V19` (currently no UI/API populates them, so all existing rows are `NULL`). |
| **R-03** | **Cross-tenant / deadlock risk in multi-unit transfer:** Locking source & destination departments/teams in inconsistent order causes deadlocks. | High | Sort `(sourceDeptId, destDeptId)` and `(sourceTeamId, destTeamId)` ascending UUID before `FOR UPDATE`, strictly following `LLD-03-TRANSACTION-AND-CONCURRENCY-DESIGN.md`. |
| **R-04** | **Workflow definition references to archived units:** Existing `WorkflowDefinition`s in `DRAFT` or `PUBLISHED` state might reference a `departmentId` that is later archived. | Low | Per **OS-DEC-07**, existing instances continue; block *new* `WorkflowDefinition` creation/publishing targeting an `ARCHIVED` department. |

---

## 2. Open Questions for Product Owner Clarification (Non-Blocking for Core Design)

1. **`LLD03-Q1` (Team–Location Constraint):** Under **OS-DEC-03**, `Team` has an optional `locationId`. If a `Department` has specific `department_locations` configured, must a `Team`'s `locationId` (when non-null) be one of its parent `Department`'s `department_locations`, or any `ACTIVE` `Location` in the tenant? *(Recommended: require it to be in parent department's `department_locations` whenever the department has >= 1 location assigned.)*
2. **`LLD03-Q2` (Department Manager Transfer Authority):** Should `POST /api/employees/{id}/transfer` be restricted exclusively to `TENANT_ORG_ADMIN`, or may a `Department Manager` transfer employees if they hold `DEPT_EMPLOYEE_MANAGE` on **both** source and destination departments? *(Recommended: `TENANT_ORG_ADMIN` only in v1 for simpler scope auditability.)*
3. **`LLD03-Q3` (Location Archive vs. `department_locations`):** When archiving a `Location` that is linked in `department_locations` (but has zero active `Team`s and zero active `TenantUser`s), should `archiveLocation` auto-unlink `department_locations` or require the admin to unlink it from active departments first? *(Recommended: block with `409` if linked to any `ACTIVE` department, or allow explicit unlink in UI.)*
