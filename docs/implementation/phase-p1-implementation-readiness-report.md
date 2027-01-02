# FlowNexus — Phase P-1 (`LLD-03` Organization Structure) Implementation-Readiness Report

**Phase:** `P-1` — Organization Structure Management (`LLD-03`)  
**Date:** `2026-12-30`  
**Status:** `READINESS_COMPLETE_AWAITING_APPROVAL_TO_IMPLEMENT`  
**Constraint Check:** Zero source code or Flyway migrations modified in this readiness assessment.

---

## 1. Requirements Comparison (`LLD-03` vs. Current Source Code)

| LLD-03 Capability | Classification | Current Source Evidence & Exact Gaps |
|---|---|---|
| **Business Unit Management** (`OS-DEC-01`) | `NOT_IMPLEMENTED` | No `business_units` table, `BusinessUnit` entity, repository, service, or `/api/business-units` endpoints. |
| **Branch Management** (`OS-DEC-01`) | `NOT_IMPLEMENTED` | No `branches` table, `Branch` entity, repository, service, or `/api/branches` endpoints. |
| **Location Management** (`OS-DEC-01`, `OS-DEC-04`) | `NOT_IMPLEMENTED` | No `locations` table, `Location` entity, repository, service, or `/api/locations` endpoints (nullable `branch_id`). |
| **Department–Location M:N Mapping** (`OS-DEC-03`) | `NOT_IMPLEMENTED` | No `department_locations` join table, `DepartmentLocation` entity, or `GET/PUT /api/departments/{id}/locations`. |
| **Department Management** (`OS-DEC-02`, `OS-DEC-07`) | `PARTIALLY_IMPLEMENTED` | `Department`, `OrganizationController` (`/api/departments`) exist, **missing** nullable `business_unit_id`, `archived_at`/`archived_by`/`archive_reason`, `FOR UPDATE` repo methods, and `GET /api/departments/{id}`. |
| **Team Management** (`OS-DEC-03`, `OS-DEC-07`) | `PARTIALLY_IMPLEMENTED` | `Team` and `/api/departments/{deptId}/teams` exist, **missing** nullable `location_id`, archival audit fields, `fk_teams_dept_tenant`, and active-employee archive guard. |
| **Employee Organizational Membership** (`OS-DEC-05`) | `PARTIALLY_IMPLEMENTED` | `TenantUser` has `primaryDepartmentId`, `primaryTeamId`; `MembershipHistory` exists, **missing** `primaryBusinessUnitId`, `primaryBranchId`, `primaryLocationId`, `MembershipHistory.computeEffectiveNow(...)`, and PG exclusion constraint `ex_mh_no_overlap`. |
| **Employee Transfer** (`OS-DEC-06`) | `NOT_IMPLEMENTED` | No `EmployeeLifecycleService.transfer(...)` or `POST /api/employees/{userId}/transfer`. Currently `MembershipHistory` is only touched on onboarding and reactivation. |
| **Automatic Non-Org Scope Revocation on Transfer** (`OS-DEC-06`) | `NOT_IMPLEMENTED` | `TenantUserRoleScope.revoke()` (`ScopeStatus.REVOKED`) exists on the entity but is never called; `IdentityUserService` only hard-deletes `TenantUserRole` on deactivate/reactivate. |
| **Scope-Aware Authorization** (`OS-DEC-08`) | `PARTIALLY_IMPLEMENTED` | `AuthorizationScopeEvaluator` already has exact-ID `switch` cases for `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `DEPARTMENT`, `TEAM` (no downward inheritance) and `V14`/`V15` already added columns to `tenant_user_role_scopes`, **missing** composite FKs (`fk_turs_bu_tenant`, `fk_turs_branch_tenant`, `fk_turs_location_tenant`), `TenantUserRoleScope` / `ResourceTargetDescriptor` factories, and `RbacService` support for BU/Branch/Location scopes. |
| **Organization Admin UI (`apps/web`)** | `PARTIALLY_IMPLEMENTED` | `OrgAdminDashboard.tsx` has Departments, Teams, Designations, Employees, RBAC, **missing** Business Units, Branches, Locations, Dept–Location mapping, Employee Transfer UI, Membership History viewer, and `client.ts` API wrappers. |
| **Reporting Hierarchy** (`OS-DEC-09`) | `REQUIRES_PRODUCT_OWNER_DECISION` *(DEFERRED)* | Preserved out of scope (`OS-DEC-09`). Do not add `manager_user_id` or `reporting_line`. |

---

## 2. Migration Plan (`V1`–`V20` Preserved)

Because `V19` (`workflow_designer_enhancements`) and `V20` (`outbox_hardening_and_dedup`) are already applied, `LLD-03` uses the next available sequence without modifying any historical migration:

1. **`apps/api/src/main/resources/db/migration/V21__organization_structure.sql`** (H2 + PostgreSQL 16.14 compatible):
   - Create `business_units`, `branches`, `locations` (with optional composite FK `(tenant_id, branch_id)` -> `branches`), and `department_locations` (composite FKs to `departments(tenant_id, id)` and `locations(tenant_id, id)`, unique `(tenant_id, department_id, location_id)`).
   - Alter `departments`: add `business_unit_id`, `archived_at`, `archived_by`, `archive_reason`, composite FK `fk_departments_bu_tenant`, index `idx_departments_tenant_bu`.
   - Alter `teams`: add `location_id`, `archived_at`, `archived_by`, `archive_reason`, composite FKs `fk_teams_location_tenant` and `fk_teams_dept_tenant`.
   - Alter `tenant_users`: add `primary_business_unit_id`, `primary_branch_id`, `primary_location_id` + composite FKs.
   - Alter `membership_history`: add `business_unit_id`, `branch_id`, `location_id`, `chk_mh_interval (valid_to IS NULL OR valid_to > valid_from)`, and composite FKs.
   - Alter `tenant_user_role_scopes`: add back-link composite FKs `fk_turs_bu_tenant`, `fk_turs_branch_tenant`, `fk_turs_location_tenant`.
2. **`apps/api/src/main/resources/db/postgresql/V22__organization_structure_pg_constraints.sql`** (PostgreSQL 16.14 only):
   - Case-insensitive unique name indexes (`LOWER(name)`) & code regex checks (`^[A-Z0-9][A-Z0-9_-]{1,63}$`) on `business_units`, `branches`, `locations`.
   - `membership_history`: `uq_membership_history_current UNIQUE (tenant_id, user_id) WHERE valid_to IS NULL` and GiST exclusion constraint `ex_mh_no_overlap` on `tstzrange(valid_from, COALESCE(valid_to, 'infinity'::timestamptz), '[)')`.

---

## 3. Exact Files to Create / Modify

### Backend (`apps/api`)
- **SharedKernel (`sharedkernel/security/` & `sharedkernel/exception/`):**
  - Create `EmployeeMembershipPort.java`, `EmployeeMembershipSnapshot.java`, `EmployeeScopeRevocationPort.java`.
  - Update `ResourceTargetDescriptor.java` (add `forBusinessUnit`, `forBranch`, `forLocation`).
  - Update `GlobalExceptionHandler.java` (map `23P01` / new unique constraint violations to `409 Conflict`).
- **`identity` Module:**
  - Update `TenantUser.java` (add `primaryBusinessUnitId`, `primaryBranchId`, `primaryLocationId`, `applyPrimaryMembership(...)`).
  - Update `TenantUserRepository.java` (add `lockEmployeeForTransfer` `FOR UPDATE`).
  - Update `TenantUserRoleScope.java` (add `businessUnit`, `branch`, `location` factories) & `TenantUserRoleScopeRepository.java` (bulk/scoped `revokeNonOrgScopesForUser`).
  - Update `IdentityUserService.java` (implement `EmployeeMembershipPort` and `EmployeeScopeRevocationPort`, extend `RbacService` / `assignRole` for `BUSINESS_UNIT`, `BRANCH`, `LOCATION` scopes).
- **`organization` Module:**
  - Create `BusinessUnit.java`, `BusinessUnitStatus.java`, `Branch.java`, `BranchStatus.java`, `Location.java`, `LocationStatus.java`, `DepartmentLocation.java`.
  - Create `BusinessUnitRepository.java`, `BranchRepository.java`, `LocationRepository.java`, `DepartmentLocationRepository.java`.
  - Update `Department.java`, `Team.java`, `MembershipHistory.java` (`computeEffectiveNow`, `businessUnitId`/`branchId`/`locationId`), `DepartmentRepository.java`, `TeamRepository.java`, `MembershipHistoryRepository.java`.
  - Create `StructureCatalogService.java` (or extend `OrganizationStructureService.java` with BU/Branch/Location/Dept-Location CRUD & archive guards + Core Config invalidation).
  - Update `EmployeeLifecycleService.java` (implement 10-step locked atomic `transfer(...)` + `OS-DEC-06` non-org scope revocation + paginated `getMembershipHistory` with `DEPT_EMPLOYEE_MANAGE`/self/OrgAdmin auth).
  - Create `StructureCatalogController.java` (`/api/business-units`, `/api/branches`, `/api/locations`) and update `OrganizationController.java` (`/api/departments/{id}`, `/locations`, `team.locationId`) & `EmployeeController.java` (`POST /api/employees/{userId}/transfer`, updated `membership-history` & `EmployeeResponse`).

### Frontend (`apps/web`)
- Update `apps/web/src/api/client.ts` (BU, Branch, Location, Dept–Location, Employee Transfer, Membership History wrappers).
- Create/update Org Admin components (`StructureCatalogPanel.tsx`, `EmployeeTransferModal.tsx`) and wire into `apps/web/src/pages/OrgAdminDashboard.tsx`.

### Tests
- `PhaseP1OrganizationStructureTest.java` (H2 `test` profile: CRUD, Dept–Location M:N, Transfer + `OS-DEC-06` revocation, Archival guards, Cross-tenant & Exact-ID scope isolation).
- `PostgresP1OrganizationStructureTest.java` (PostgreSQL 16.14 `postgres` profile: `V21` + `V22` migrations, `ex_mh_no_overlap` exclusion constraint, concurrent transfer lock order, historical workflow preservation).
- Run `ModuleBoundaryTest` (ArchUnit) + `npm run build` (`apps/web`).

---

## 4. Dependencies & Acceptance Criteria

- **Dependencies:** `P-0A` & `P-0B` completed (PASS). `OS-DEC-01`–`09` preserved (`OS-DEC-09` reporting hierarchy remains deferred). No `P-2`–`P-5` dependencies.
- **Acceptance Criteria:**
  1. `V21` applies cleanly on H2 and PostgreSQL 16.14; `V22` applies cleanly on PostgreSQL 16.14.
  2. Business Units, Branches, Locations, and Dept–Location M:N mappings work per `OS-DEC-01`–`04`.
  3. Employee transfer (`POST /api/employees/{userId}/transfer`) acquires locks in global order, updates `TenantUser` + `MembershipHistory` atomically, revokes old non-`ORGANIZATION` `TenantUserRoleScope` rows (`REVOKED`), does not auto-grant new scopes (`OS-DEC-06`), and records audit events.
  4. Archiving blocks active child units/employees/pending invitations while preserving historical workflow instances (`OS-DEC-07`).
  5. Exact-ID scope matching (`OS-DEC-08`) and fail-closed authorization pass across cross-tenant and cross-unit tests.
  6. `ModuleBoundaryTest`, H2 suite, PostgreSQL 16.14 suite, and `apps/web` TypeScript build all pass.
