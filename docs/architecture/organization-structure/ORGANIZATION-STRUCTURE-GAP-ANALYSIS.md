# FlowNexus — Organization Structure Completion: Gap Analysis & Architecture Discovery

- **Document:** `ORGANIZATION-STRUCTURE-GAP-ANALYSIS.md`
- **Status:** `DISCOVERY — NO IMPLEMENTATION STARTED`
- **Date:** 2026-12-12
- **Baseline:**
  - LLD-02 Designation Management v1.5 (Phases A–D conditionally accepted; browser visual verification pending — see [LLD-02-FINAL-ACCEPTANCE.md](file:///E:/Nexora%20v.1/docs/architecture/organization-discovery/LLD-02-FINAL-ACCEPTANCE.md))
  - Hybrid RBAC & Scope Model (`V14`/`V15` `tenant_user_role_scopes` + `AuthorizationScopeEvaluator`)

> **Scope Notice:** This is a read-only discovery and gap-analysis document. No code, Flyway migrations, database schemas, or frontend files were modified. No Product Owner decisions are made silently here.

---

## 1. Executive Summary

### Existing Capabilities (Implemented & Verified)
- **Organization & OrganizationSettings:** Full tenant root (`organizations` in `modules/platform`, `organization_settings` in `modules/organization`) with profile metadata, activation lifecycle, `designation_enabled`, and atomic Core Configuration versioning/invalidation (`V1`–`V18`).
- **Departments & Teams:** Flat two-level hierarchy (`Organization → Department → Team`) with create, rename, archive, and list APIs and Org Admin UI.
- **Designations:** Complete tenant-scoped designation catalog (`ACTIVE → ARCHIVED`), `EmployeeDesignationPort` cross-module contract, monotonic `[valid_from, valid_to)` `employee_designation_history` with PostgreSQL `ex_edh_no_overlap` exclusion constraint, and UI integration.
- **Employees & Primary Membership:** `TenantUser` stores single nullable `primary_department_id`, `primary_team_id`, and `designation_id`, backed by `membership_history` (department + team intervals) and `employee_designation_history`.
- **Hybrid RBAC Scope Infrastructure:** `ScopeType` and `tenant_user_role_scopes` (`V14`/`V15`) **already define** `BUSINESS_UNIT`, `BRANCH`, and `LOCATION` columns and `AuthorizationScopeEvaluator` switch cases, even though the backing entities/tables do not exist yet.

### Proposed Capabilities (Missing Today)
- **Business Units** (`business_units` table, entity, CRUD, optional parent for departments).
- **Branches** (`branches` table, entity, CRUD, tenant-scoped).
- **Locations** (`locations` table, entity, CRUD, tenant-scoped, multi-location department association).
- **Optional Secondary / Additional Employee Organizational Memberships** (currently only a single `primary_department_id` + `primary_team_id` exists).
- **Employee Transfer Workflow** (currently no dedicated transfer API/UI for moving employees across departments, teams, branches, or locations while atomically updating `membership_history`).
- **Organizational Hierarchy & Reporting Relationships** (no `manager_id` / reporting-line entity on `TenantUser` or org units).
- **Hardened Archive Guards for Departments & Teams** (`archiveDepartment` does not check active employees, pending invitations, or workflow references; `archiveTeam` performs no reference checks at all).

### Decisions Requiring Product Owner Approval
See **Section 11** (`OS-DEC-01` through `OS-DEC-08`) — covering optional hierarchy rules, multi-location department semantics, primary vs. secondary memberships, manager/reporting-line modeling, archive policies, hierarchical scope inheritance vs. explicit scope grants, and Core Configuration invalidation triggers.

---

## 2. Existing Implementation Inventory

| Entity / Concept | Status | Database Table & Key FKs | Backend Module & Entity | Existing APIs | Frontend Screens | Authorization & Scope | Migrations / Tests |
|---|---|---|---|---|---|---|---|
| **Organization** | **Implemented** | `organizations` (`id`, `tenant_id` UNIQUE, `org_code`, `name`, `status`, `legal_name`, `industry`, `country`, `timezone`, `contact_email`); `organization_settings` (`V2`, `V16`, `V17`) | `modules/platform`: `Organization`; `modules/organization`: `OrganizationSettings` | Platform CRUD + `GET/PATCH /api/organization/settings`, `GET/PUT/POST /api/organization/core-config*` | `SuperAdminDashboard`, `OrgAdminDashboard` (`Settings`) | `PLATFORM_SUPER_ADMIN` (platform); `TENANT_ORG_ADMIN` (settings/core-config) | `V1`, `V2`, `V12`, `V16`, `V17`; covered in `Phase1`, `Phase2`, `Phase5`, `PhaseB` tests |
| **Business Units** | **Missing** (scope placeholder only) | **No table.** Column `business_unit_id UUID` exists without FK in `tenant_user_role_scopes` (`V14`) | None (`ScopeType.BUSINESS_UNIT` & `AuthorizationScopeEvaluator` case exist only) | None | None | `AuthorizationScopeEvaluator.scopeMatchesTarget` checks `scope.getBusinessUnitId().equals(target.businessUnitId())`, but `ResourceTargetDescriptor` helpers always pass `null` | `V14` column only; no entity or tests |
| **Departments** | **Implemented** (archive guard incomplete) | `departments` (`id`, `tenant_id`, `organization_id`, `name`, `status`, `uq_departments_tenant_name`, `uq_departments_tenant_id`) | `modules/organization`: `Department`, `DepartmentStatus`, `OrganizationStructureService` | `GET/POST /api/departments`, `PATCH /api/departments/{id}`, `POST /api/departments/{id}/archive` | `OrgAdminDashboard` (`Overview`, `Departments`, `Employees`, `Workflows`) | `SCOPE_TENANT` (list); `TENANT_ORG_ADMIN` (create/archive); `ORG_EMPLOYEE_MANAGE` or `DEPT_EMPLOYEE_MANAGE` (rename) | `V2`, `V14`; `Phase2OrganizationAndInvitationTest` |
| **Teams** | **Implemented** (archive guard incomplete) | `teams` (`id`, `tenant_id`, `department_id` FK, `name`, `status`, `uq_teams_tenant_dept_name`, `uq_teams_tenant_id`) | `modules/organization`: `Team`, `TeamStatus`, `OrganizationStructureService` | `GET/POST /api/departments/{deptId}/teams`, `PATCH/POST .../teams/{teamId}(/archive)` | `OrgAdminDashboard` (`Departments` → Teams panel, `Employees` invite/reactivate) | `SCOPE_TENANT` (list); `TENANT_ORG_ADMIN` (create/rename/archive) | `V2`, `V14`; `Phase2OrganizationAndInvitationTest` |
| **Branches** | **Missing** (scope placeholder only) | **No table.** Column `branch_id UUID` exists without FK in `tenant_user_role_scopes` (`V14`). *(Note: `workflow_parallel_branches` is unrelated workflow runtime state.)* | None (`ScopeType.BRANCH` & `AuthorizationScopeEvaluator` case exist only) | None | None | `AuthorizationScopeEvaluator` checks `branchId`, never populated by `ResourceTargetDescriptor` factory methods | `V14` column only; no entity or tests |
| **Locations** | **Missing** (scope placeholder only) | **No table.** Column `location_id UUID` exists without FK in `tenant_user_role_scopes` (`V14`) | None (`ScopeType.LOCATION` & `AuthorizationScopeEvaluator` case exist only) | None | None | `AuthorizationScopeEvaluator` checks `locationId`, never populated by `ResourceTargetDescriptor` factory methods | `V14` column only; no entity or tests |
| **Designations** | **Implemented** (LLD-02 Phases A–D) | `designations`, `employee_designation_history` (`V17`, `V18`: `btree_gist`, `ex_edh_no_overlap`, `uq_emp_desig_history_current`, `uq_designations_tenant_name_ci`) | `modules/organization`: `Designation`, `EmployeeDesignationHistory`, `DesignationService` | `/api/designations*`, `PUT /api/employees/{id}/designation`, `GET /api/employees/{id}/designation-history` | `DesignationManagementPanel`, `EmployeeDesignationPanel` in `OrgAdminDashboard` & `DeptManagerDashboard` | `TENANT_ORG_ADMIN` (CRUD/archive); `TENANT_ORG_ADMIN` or scoped `DEPT_EMPLOYEE_MANAGE` (assign/clear); Org Admin / scoped manager / self (history) | `V17`, `V18`; `PhaseA–C`, `PostgresV17AndV18`, `PostgresPhaseB`, `PostgresPhaseC` |
| **Employees** | **Implemented** | `tenant_users` (`id`, `tenant_id`, `organization_id`, `user_code`, `normalized_email`, `status`, `primary_department_id`, `primary_team_id`, `designation_id`, `email_verified`) | `modules/identity`: `TenantUser`, `IdentityUserService`; `modules/organization`: `EmployeeLifecycleService` | `GET /api/employees`, `GET /api/employees/{id}`, `POST .../deactivate`, `POST .../reactivate-challenge`, `POST .../reactivate` | `OrgAdminDashboard` (`Employees`), `DeptManagerDashboard` (`Team Members`) | `SCOPE_TENANT` + `TENANT_ORG_ADMIN` or scoped `DEPT_EMPLOYEE_MANAGE`; self-read | `V1`, `V2`, `V13`, `V14`, `V17` |
| **Employee Organizational Assignments** | **Partially Implemented** | `tenant_users` (single primary dept/team/designation) + `membership_history` (`department_id`, `team_id`, `valid_from`, `valid_to`, `changed_by`, `reason`) + `employee_designation_history` | `MembershipHistory` (written on invite accept, deactivate, reactivate); `EmployeeDesignationHistory` (full lifecycle) | `GET /api/employees/{id}/membership-history` (`TENANT_ORG_ADMIN` only); **no transfer endpoint** | Designation & History UI exists; **no membership history / transfer UI** | No BU/Branch/Location assignments; no secondary memberships | `V2`, `V17`, `V18` |
| **Hierarchy & Reporting Relationships** | **Missing** | **No table or column** for `manager_id`, `reports_to_user_id`, or `parent_department_id` | None | None | None | No reporting-line authorization or lookup | None |

---

## 3. Current ER / Data Model Summary

```mermaid
erDiagram
    ORGANIZATIONS ||--|| ORGANIZATION_SETTINGS : "has"
    ORGANIZATIONS ||--o{ DEPARTMENTS : "owns"
    DEPARTMENTS ||--o{ TEAMS : "contains"
    ORGANIZATIONS ||--o{ DESIGNATIONS : "defines"
    ORGANIZATIONS ||--o{ TENANT_USERS : "employs"
    DEPARTMENTS ||--o{ TENANT_USERS : "primary_department_id"
    TEAMS ||--o{ TENANT_USERS : "primary_team_id"
    DESIGNATIONS ||--o{ TENANT_USERS : "designation_id (nullable)"
    TENANT_USERS ||--o{ MEMBERSHIP_HISTORY : "dept/team history"
    TENANT_USERS ||--o{ EMPLOYEE_DESIGNATION_HISTORY : "designation history"
    TENANT_USERS ||--o{ TENANT_USER_ROLES : "has roles"
    TENANT_USER_ROLES ||--o{ TENANT_USER_ROLE_SCOPES : "scoped by (dept/team/bu/branch/loc)"
    DEPARTMENTS ||--o{ INVITATIONS : "targets"
    TEAMS ||--o{ INVITATIONS : "targets"
    DESIGNATIONS ||--o{ INVITATIONS : "optional designation"
```

---

## 4. Missing Capabilities & Existing Structural Gaps

1. **Unbacked Scope Columns in `tenant_user_role_scopes`:**
   - `V14__authorization_security_remediation.sql` created `business_unit_id`, `branch_id`, and `location_id` columns (and `CHECK` constraint consistency) with **no foreign keys** because the tables do not exist yet.
   - `ResourceTargetDescriptor` factory methods (`forOrganization`, `forDepartment`, `forTeam`, `forResource`, `forInstance`, `forTask`) always pass `null` for `businessUnitId`, `branchId`, and `locationId`.
2. **No Optional Layers Above or Beside Departments:**
   - Tenants cannot configure `Business Units`, `Branches`, or `Locations`.
   - `Department` has no optional `business_unit_id` parent and no many-to-many association with `Location` or `Branch`.
3. **No Employee Transfer API or UI:**
   - `EmployeeLifecycleService` updates `primary_department_id`/`primary_team_id` and `membership_history` only on **invitation acceptance**, **deactivation**, and **reactivation**.
   - There is no API or UI to transfer an **active** employee between departments, teams, branches, or locations while atomically closing and opening `membership_history`.
4. **No Secondary / Matrix Organizational Memberships:**
   - `TenantUser` and `membership_history` support only a single department + single team.
5. **No Reporting Relationships:**
   - No `reports_to_user_id` or dotted-line reporting table exists for manager approvals or org charts.
6. **Weak Archive Guards on Departments & Teams:**
   - `OrganizationStructureService.archiveDepartment` checks active teams only; it does **not** check active employees (`tenant_users`), pending invitations (`invitations`), or active workflow definitions/tasks.
   - `OrganizationStructureService.archiveTeam` performs **no** reference checks at all.
   - Neither acquires `PESSIMISTIC_WRITE` (`FOR UPDATE`) locks on `Department`/`Team` rows in a documented lock order.
7. **Missing Composite FKs on `V2` Tables:**
   - Unlike `V14`/`V17`, `teams.department_id`, `membership_history.department_id/team_id`, and `invitations.department_id/team_id` reference single-column PKs rather than composite `(tenant_id, id)` FKs.

---

## 5. Target Conceptual Entity Model

To support diverse tenants (e.g., **Example A — Manufacturing**: multiple BUs → branches → production departments → teams across multiple factory locations; **Example B — IT Company**: Engineering, Finance, DevOps, Management directly under Organization with teams and office locations and zero BUs) **without hardcoded industry assumptions**, every layer beyond `Organization` remains tenant-configurable and optional:

```mermaid
erDiagram
    ORGANIZATIONS ||--o{ BUSINESS_UNITS : "0..* optional"
    ORGANIZATIONS ||--o{ BRANCHES : "0..* optional"
    ORGANIZATIONS ||--o{ LOCATIONS : "0..* optional"
    ORGANIZATIONS ||--o{ DEPARTMENTS : "0..*"
    BUSINESS_UNITS ||--o{ DEPARTMENTS : "0..* optional parent"
    BRANCHES ||--o{ LOCATIONS : "0..* optional grouping"
    DEPARTMENTS ||--o{ TEAMS : "0..*"
    DEPARTMENTS ||--o{ DEPARTMENT_LOCATIONS : "0..*"
    LOCATIONS ||--o{ DEPARTMENT_LOCATIONS : "0..*"
    ORGANIZATIONS ||--o{ DESIGNATIONS : "0..* (LLD-02)"
    ORGANIZATIONS ||--o{ TENANT_USERS : "0..*"
    TENANT_USERS ||--o{ EMPLOYEE_ORG_ASSIGNMENTS : "1 primary + 0..* secondary"
    TENANT_USERS ||--o{ MEMBERSHIP_HISTORY : "temporal [valid_from, valid_to)"
    TENANT_USERS ||--o{ EMPLOYEE_DESIGNATION_HISTORY : "temporal (LLD-02)"
    TENANT_USERS ||--o{ REPORTING_RELATIONSHIPS : "0..* (if PO approves)"
```

### Relationship Cardinalities
- `Organization` `1 — 0..*` `BusinessUnit` (optional; tenant may have zero BUs).
- `BusinessUnit` `0..1 — 0..*` `Department` (nullable `business_unit_id` allows flat orgs and mixed orgs).
- `Organization` `1 — 0..*` `Branch` (optional).
- `Branch` `0..1 — 0..*` `Location` (optional; location can exist directly under Organization or within a Branch).
- `Department` `0..* — 0..*` `Location` via `department_locations` join table (supports departments spanning multiple offices/factories).
- `Department` `1 — 0..*` `Team`.
- `TenantUser` `1 — 0..1` primary `Department` / `Team` (existing `tenant_users` pointers preserved) + `0..*` optional `BusinessUnit` / `Branch` / `Location` (and secondary memberships if PO approves).
- All new tables carry `tenant_id`, `UNIQUE (tenant_id, id)`, composite `(tenant_id, <fk>)` foreign keys, `status` (`ACTIVE → ARCHIVED` terminal lifecycle), and `created_at`/`updated_at`.

---

## 6. Structural Design Questions Evaluation

| # | Question | Assessment & Recommendation | PO Decision Needed? |
|---|---|---|---|
| 1 | Can a tenant have zero, one, or multiple business units? | **Yes.** Must be optional (`0..*`) and controlled via a feature toggle or simply creating zero rows so IT/SMB tenants are unaffected. | Confirm toggle vs. always-optional (`OS-DEC-01`) |
| 2 | Can departments exist directly under an organization or under a business unit? | **Yes.** Nullable `departments.business_unit_id` supports both root-level departments and BU-scoped departments simultaneously. | Confirm whether root + BU mixing is allowed (`OS-DEC-02`) |
| 3 | Can a department operate across multiple locations? | **Yes.** Use a tenant-scoped `department_locations` join table (`(tenant_id, department_id, location_id)`) instead of a single FK on `departments`. | Confirm (`OS-DEC-03`) |
| 4 | Can a team belong to a department? | **Already implemented.** `teams.department_id` is mandatory today. Whether teams may also optionally link to a specific `location_id` should be decided. | Optional team-location link (`OS-DEC-03`) |
| 5 | Can a business unit contain multiple departments? | **Yes.** One-to-many from `business_units` to `departments`. | Covered by `OS-DEC-02` |
| 6 | Can an organization have multiple branches? | **Yes.** Tenant-scoped `branches` (`0..*`) with optional `locations.branch_id` FK. | Confirm branch ↔ location hierarchy (`OS-DEC-04`) |
| 7 | Can employees have a primary department/team and additional organizational memberships? | **Currently only primary dept/team exists.** Adding `employee_org_assignments` (`PRIMARY` / `SECONDARY`) supports matrixed teams without breaking `tenant_users` or `EmployeeDesignationPort`. | Confirm if secondary memberships are in v1 scope (`OS-DEC-05`) |
| 8 | How should employee transfers between departments, teams, branches, and locations work? | Dedicated transactional `POST /api/employees/{id}/transfer` following global lock ordering, atomically updating pointers + closing/opening history intervals with `saveAndFlush(open)` (matching LLD-02). Transfers must **not** auto-grant or carry over elevated role scopes without explicit admin action. | Confirm role-scope handling on transfer (`OS-DEC-06`) |
| 9 | How should historical assignments be preserved? | Extend the LLD-02 pattern: `[valid_from, valid_to)` microsecond intervals, `btree_gist` non-overlap exclusion constraint, and partial unique index for open row (`WHERE valid_to IS NULL`). Never delete or overwrite historical rows. | None (established by LLD-02) |
| 10 | How should archival/deactivation affect existing employees, invitations, and workflow records? | Hardening recommended: block archiving any `BusinessUnit`, `Branch`, `Location`, `Department`, or `Team` that has active children, active employees, or pending invitations (`409 Conflict` under `FOR UPDATE`), matching LLD-02 `archiveDesignation`. Preserve historical workflow instances and audit records untouched. | Confirm policy for open workflow tasks referencing an archived unit (`OS-DEC-07`) |

---

## 7. Security & Hybrid RBAC Authorization Implications

1. **Membership ≠ Permission:** Department, Team, Business Unit, Branch, or Location membership **must never** implicitly grant permissions or roles.
2. **Authoritative Scopes:** `tenant_user_role_scopes` (`ACTIVE` rows only) remains the single source of truth evaluated by `AuthorizationScopeEvaluator`.
3. **Resolving Scope FK Integrity:** Once `business_units`, `branches`, and `locations` exist, composite `(tenant_id, id)` foreign keys can be added to `tenant_user_role_scopes` (after verifying no orphan non-null IDs exist).
4. **No Silent Privilege Expansion on Restructure:** Moving a `Department` into a `BusinessUnit`, moving a `Location` into a `Branch`, or transferring an employee **must not** automatically create, widen, or transfer `tenant_user_role_scopes`.
5. **Hierarchy Scope Inheritance Question:** Today `AuthorizationScopeEvaluator` performs **exact-ID matching** (`scope.getBusinessUnitId().equals(target.businessUnitId())`). Whether a `BUSINESS_UNIT` scope should automatically match child `Department`/`Team` targets (or a `BRANCH` scope match child `Location` targets) is a **critical security decision requiring explicit PO approval** (`OS-DEC-08`).
6. **Global Lock Order Extension:** Extend the LLD-02 lock order to prevent deadlocks:
   `OrganizationSettings → BusinessUnit → Branch → Location → Department → Team → Designation (UUID asc) → Invitation (UUID asc) → TenantUser (UUID asc)`
7. **Core Configuration Invalidation:** Structural changes to `BusinessUnit`, `Branch`, `Location`, `Department`, `Team` should publish `CoreSecurityConfigChangedEvent` synchronously within the same transaction (locking `OrganizationSettings` first).

---

## 8. API & Frontend Gaps

- **Missing Backend APIs:**
  - `GET/POST /api/business-units`, `GET/PATCH /api/business-units/{id}`, `POST /api/business-units/{id}/archive`
  - `GET/POST /api/branches`, `GET/PATCH /api/branches/{id}`, `POST /api/branches/{id}/archive`
  - `GET/POST /api/locations`, `GET/PATCH /api/locations/{id}`, `POST /api/locations/{id}/archive`
  - `PUT /api/departments/{id}/locations` (manage `department_locations`)
  - `POST /api/employees/{id}/transfer` (atomic transfer with history)
  - Optional: `GET/POST/DELETE /api/employees/{id}/memberships` (if secondary memberships approved)
  - Optional: `GET/PUT /api/employees/{id}/manager` (if reporting relationships approved)
  - Role-scope management APIs exposing `BUSINESS_UNIT`, `BRANCH`, and `LOCATION` targets
- **Missing Frontend Screens (`apps/web`):**
  - `Business Units`, `Branches`, and `Locations` management panels in `OrgAdminDashboard`
  - Department form updates (optional parent `Business Unit`, assigned `Locations`)
  - Employee `Transfer` modal/panel and `Membership History` viewer (in addition to existing `Designation & History`)
  - Role-scope assignment selector supporting `BUSINESS_UNIT`, `BRANCH`, `LOCATION`
  - Optional visual org-tree / hierarchy viewer

---

## 9. Migration & Backward Compatibility Considerations

- **Forward-Only Migrations:** Never modify `V1–V18`. New tables and columns should be introduced in `V19+` (PostgreSQL-specific constraints in `db/postgresql/V20+`).
- **Non-Breaking Nullable Additions:** `departments.business_unit_id`, `locations.branch_id`, `tenant_users.primary_business_unit_id`, `primary_branch_id`, `primary_location_id` must all be **nullable** so existing tenants continue operating unchanged.
- **Pre-FK Data Check for `tenant_user_role_scopes`:** Before adding composite FKs on `business_unit_id`, `branch_id`, and `location_id`, validate that no existing rows contain dangling non-null UUIDs.
- **Historical Table Backfill:** Existing `membership_history` rows remain valid with null `business_unit_id` / `branch_id` / `location_id`.

---

## 10. Risks

| Risk | Severity | Mitigation |
|---|---|---|
| Deadlocks across nested org units during archive/transfer | High | Enforce single global lock order starting with `OrganizationSettings` |
| Hibernate `INSERT`-before-`UPDATE` violations on partial unique indexes | High | Follow LLD-02 rule: always `saveAndFlush(open)` before inserting new open history rows |
| Implicit privilege escalation if BU/Branch scope inheritance is added carelessly | High | Require explicit PO decision (`OS-DEC-08`); default to fail-closed exact matching until approved |
| Orphaned employees/invitations/tasks on `Department`/`Team` archive | Medium | Harden `archiveDepartment` and `archiveTeam` to check active references under `FOR UPDATE` |
| Cross-tenant FK drift on legacy `V2` tables | Medium | Add composite `(tenant_id, id)` FKs on all new tables and schedule safe hardening for legacy `V2` tables |

---

## 11. Unresolved Product Owner Decisions

| ID | Decision Required | Options |
|---|---|---|
| **OS-DEC-01** | Should `Business Units`, `Branches`, and `Locations` be gated by per-tenant feature toggles (like `designation_enabled`) or always available as optional `0..*` catalogs? | (A) Per-tenant toggles in `organization_settings` · (B) Always available, zero rows = unused |
| **OS-DEC-02** | May a single tenant mix root-level departments (`business_unit_id = NULL`) and BU-scoped departments simultaneously? | (A) Allow mixed · (B) All-or-nothing when BUs are enabled |
| **OS-DEC-03** | Should `Department ↔ Location` be many-to-many (`department_locations`), and may `Team` also optionally specify a `location_id`? | (A) M:N Dept–Location + optional Team–Location · (B) M:N Dept–Location only |
| **OS-DEC-04** | Can `Location` exist independently under `Organization`, or must every `Location` belong to a `Branch`? | (A) Optional `locations.branch_id` · (B) Required `locations.branch_id` when branches exist |
| **OS-DEC-05** | Are secondary/additional employee organizational memberships (matrix orgs) required in the next phase? | (A) Primary only first, secondary later · (B) Primary + secondary together |
| **OS-DEC-06** | When an active employee is transferred, what happens to their existing `tenant_user_role_scopes`? | (A) Auto-revoke scoped non-org grants & require re-grant · (B) Leave unchanged for explicit admin review · (C) Prompt admin during transfer |
| **OS-DEC-07** | Should archiving a `Department`/`Team`/`BU`/`Branch`/`Location` be blocked if open workflow tasks reference it? | (A) Block (`409`) until reassigned/completed · (B) Allow archive for future use while keeping open tasks active |
| **OS-DEC-08** | Should `BUSINESS_UNIT` / `BRANCH` scopes in RBAC inherit downward to child departments/teams/locations, or remain exact-ID match only? | (A) Exact-ID match only (fail-closed) · (B) Explicit downward inheritance computed from verified tenant hierarchy |
| **OS-DEC-09** | Is a `reporting_relationships` / `manager_id` hierarchy required in this phase or deferred? | (A) Defer to later LLD · (B) Include single `reports_to_user_id` now |

---

## 12. Recommended Implementation Sequence (After PO Approval)

1. **LLD-03 Specification (Docs Only):** Resolve `OS-DEC-01` through `OS-DEC-09` and finalize exact schema, lock order, RBAC inheritance rules, and API contracts.
2. **Phase A — Schema & Entities:** Forward-only `V19` / `V20` migrations (`business_units`, `branches`, `locations`, `department_locations`, nullable FKs on `departments`, `tenant_users`, `membership_history`, `tenant_user_role_scopes`), entities, repositories, and PostgreSQL 16 verification.
3. **Phase B — Services, Archive Hardening & APIs:** CRUD + hardened `FOR UPDATE` archive guards (including `Department` & `Team`), `ResourceTargetDescriptor` population, Core Config invalidation events, and ArchUnit/PostgreSQL tests.
4. **Phase C — Employee Transfers & Scope Integration:** Transactional `transfer` API (`saveAndFlush` history protocol), optional secondary memberships (per `OS-DEC-05`), and RBAC scope evaluation updates (per `OS-DEC-08`).
5. **Phase D — Frontend & E2E Verification:** `OrgAdminDashboard` panels for BUs/Branches/Locations, Department location assignment, Employee Transfer & Membership History UI, and full API + browser verification.
