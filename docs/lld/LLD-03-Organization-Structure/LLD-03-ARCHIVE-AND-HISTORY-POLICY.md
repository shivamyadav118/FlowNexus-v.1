# LLD-03 — Archive & History Policy

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Authoritative PO Decisions:** **OS-DEC-07**, **OS-DEC-08**

---

## 1. Terminal Archive Lifecycle (`ACTIVE → ARCHIVED`)

Every structural entity (`BusinessUnit`, `Branch`, `Location`, `Department`, `Team`) follows the same terminal lifecycle as `Designation` in LLD-02:
- Created in `ACTIVE` status.
- Transitions to `ARCHIVED` via `POST .../{id}/archive` (records `archivedAt`, `archivedBy`, `archiveReason`).
- **No reactivation of archived structural units:** Once `ARCHIVED`, a unit cannot transition back to `ACTIVE` (if needed again, a new unit is created). This preserves historical referential integrity and avoids ambiguous audit timelines.

---

## 2. Parent–Child & Reference Archive Preconditions

Before archiving any structural unit (under `FOR UPDATE` lock in global lock order), the backend enforces:

| Unit Being Archived | Blocking Conditions (`409 Conflict`) | Allowed Even If Referenced |
|---|---|---|
| **BusinessUnit** | Any `ACTIVE` `Department` with `business_unit_id = bu.id` | Archived `Departments`, historical `membership_history`, historical `WorkflowInstance`s |
| **Branch** | Any `ACTIVE` `Location` with `branch_id = branch.id` | Archived `Locations`, historical `membership_history`, historical `WorkflowInstance`s |
| **Location** | Any `ACTIVE` `Team` with `location_id = loc.id`, OR any `ACTIVE` `Department` exclusively linked if enforced, OR any `ACTIVE` `TenantUser` with `primary_location_id = loc.id` | Historical `membership_history`, historical `WorkflowInstance`s |
| **Department** | Any `ACTIVE` `Team` in department, OR any `ACTIVE` `TenantUser` with `primary_department_id = dept.id`, OR any `PENDING` `Invitation` targeting department | Historical `membership_history`, closed/historical `WorkflowInstance`s, existing active `WorkflowInstance`s (**OS-DEC-07**) |
| **Team** | Any `ACTIVE` `TenantUser` with `primary_team_id = team.id`, OR any `PENDING` `Invitation` targeting team | Historical `membership_history`, existing `WorkflowInstance`s (**OS-DEC-07**) |

*(Note: This fixes the existing gap in `OrganizationStructureService.archiveDepartment` / `archiveTeam` identified in `ORGANIZATION-STRUCTURE-GAP-ANALYSIS.md`, where `archiveTeam` previously performed zero reference checks and `archiveDepartment` did not check active employees or pending invitations.)*

---

## 3. Behavior After Archival (**OS-DEC-07**)

1. **New Assignments & Invitations:** Archived units are rejected (`409 Conflict`) when creating/updating child units, inviting employees, reactivating employees, or transferring employees.
2. **New Workflow Definitions:** `WorkflowDefinitionService` must reject creating/publishing a new workflow definition that targets an `ARCHIVED` department/unit (`409 Conflict`).
3. **Existing Workflow Instances:** Existing `WorkflowInstance` and `WorkflowTask` records referencing an archived department/unit **continue executing normally** using their preserved references and historical context.
4. **History & Reporting:** `MembershipHistory` and `AuditEvent` records continue displaying archived unit names/codes via historical lookups (`?includeArchived=true`).
5. **Authorization:** Archiving a unit never widens or transfers permissions; existing `REVOKED` or unit-scoped `TenantUserRoleScope` rows referencing an archived unit cannot match new active targets.
