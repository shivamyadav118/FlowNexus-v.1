# LLD-03 — Backend Design

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Module Boundary Baseline:** Enforced by [ModuleBoundaryTest.java](file:///E:/Nexora%20v.1/apps/api/src/test/java/com/flownexus/architecture/ModuleBoundaryTest.java) (modules cannot access another module's `infrastructure..` package; `sharedkernel` cannot depend on `modules..` or `spring.data.jpa`).

---

## 1. Module Ownership & Cross-Module Contracts

| Component | Module | Responsibility |
|---|---|---|
| `BusinessUnit`, `Branch`, `Location`, `DepartmentLocation`, `Department`, `Team`, `MembershipHistory` | `modules/organization` (`domain` + `infrastructure` + `application` + `api`) | Structural hierarchy CRUD, archive guards, employee transfer orchestration, Core Config invalidation. |
| `TenantUser`, `TenantUserRole`, `TenantUserRoleScope`, `AuthorizationScopeEvaluator` | `modules/identity` | Stores nullable raw UUID pointers (`primaryDepartmentId`, `primaryTeamId`, `primaryBusinessUnitId`, `primaryBranchId`, `primaryLocationId`), revokes non-ORG scopes on transfer, evaluates exact-ID scopes. **Zero `modules/organization` imports.** |
| `EmployeeMembershipPort`, `EmployeeMembershipSnapshot`, `ScopeRevocationPort` (or extended identity port) | `sharedkernel/security` | Narrow immutable DTOs & port interfaces implemented by `modules/identity` (`IdentityUserService` / `RbacService`) and invoked by `modules/organization`. |

### Proposed `sharedkernel/security` Port Contracts
- `EmployeeMembershipPort`:
  - `Optional<EmployeeMembershipSnapshot> readSnapshot(UUID tenantId, UUID userId)` (non-locking JPQL projection)
  - `EmployeeMembershipSnapshot lockEmployeeForTransfer(UUID tenantId, UUID userId)` (`PESSIMISTIC_WRITE` on `TenantUser`)
  - `void applyPrimaryMembership(UUID tenantId, UUID userId, UUID deptId, UUID teamId, UUID buId, UUID branchId, UUID locationId, Instant now)`
  - `boolean existsActiveEmployeeInDepartment(UUID tenantId, UUID departmentId)`
  - `boolean existsActiveEmployeeInTeam(UUID tenantId, UUID teamId)`
  - `boolean existsActiveEmployeeInLocation(UUID tenantId, UUID locationId)`
- `EmployeeScopeRevocationPort`:
  - `int revokeNonOrgScopesForUser(UUID tenantId, UUID userId, UUID actorId, String reason, Instant now)` — atomically marks `ACTIVE` `TenantUserRoleScope` rows where `scopeType != ORGANIZATION` as `REVOKED` (see **OS-DEC-06**).

---

## 2. Domain Entities & Status Lifecycle

- `BusinessUnitStatus`, `BranchStatus`, `LocationStatus`, `DepartmentStatus`, `TeamStatus`: all share `ACTIVE` and `ARCHIVED` (terminal state via `archive(UUID actorId, String reason, Instant now)`).
- Code normalization: `code.trim().toUpperCase(Locale.ROOT)` matching `^[A-Z0-9][A-Z0-9_-]{1,63}$` (identical to LLD-02 `Designation`).
- `MembershipHistory`:
  - Add `computeEffectiveNow(Instant now, Instant previousValidFrom)` (microsecond-truncated, `max(truncatedNow, previousValidFrom + 1 µs)`) identical to `EmployeeDesignationHistory.computeEffectiveNow` so `ex_mh_no_overlap` and `uq_membership_history_current` are never violated.

---

## 3. Application Services

1. **`OrganizationStructureService`** (extended or split cleanly into `StructureCatalogService` + `OrganizationStructureService` inside `modules/organization/application`):
   - **BusinessUnit:** `create`, `update`, `archive`, `list`, `get`.
   - **Branch:** `create`, `update`, `archive`, `list`, `get`.
   - **Location:** `create` (optional `branchId`), `update` (validate new `branchId` is active in same tenant), `archive`, `list`, `get`.
   - **Department:** `create` (optional `businessUnitId`, optional `locationIds`), `update` (rename / reassign active `businessUnitId`), `setLocations`, `archive`.
   - **Team:** `create` (optional `locationId` — if set, validate `locationId` is active and associated with parent department if `department_locations` are configured, or active in tenant; see Open Question `LLD03-Q1`), `update`, `archive`.
   - **Core Configuration Invalidation:** Every structural create/update/archive of `BusinessUnit`, `Branch`, `Location`, `Department`, `Team`, or `DepartmentLocation` locks `OrganizationSettings FOR UPDATE` first and publishes synchronous `CoreSecurityConfigChangedEvent` (using existing `TransactionSynchronizationManager` deduplication).
2. **`EmployeeLifecycleService`** (extended with `transfer(...)` and `getMembershipHistory(...)`):
   - `transfer(UUID tenantId, UUID userId, TransferCommand cmd, AuthenticatedPrincipal actor)` — see [LLD-03-EMPLOYEE-TRANSFER-LIFECYCLE.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-EMPLOYEE-TRANSFER-LIFECYCLE.md).
   - `getMembershipHistory(...)` — accessible to `TENANT_ORG_ADMIN`, scoped `DEPT_EMPLOYEE_MANAGE` manager, or self (`userId.equals(actor.actorId())`).

---

## 4. Global Exception Mapping (`GlobalExceptionHandler`)

Extend `DESIGNATION_CONFLICT_CONSTRAINTS` (rename/generalize to `CONFLICT_CONSTRAINTS`) to map:
- `uq_business_units_tenant_code`, `uq_business_units_tenant_name_ci` → `409 Conflict`
- `uq_branches_tenant_code`, `uq_branches_tenant_name_ci` → `409 Conflict`
- `uq_locations_tenant_code`, `uq_locations_tenant_name_ci` → `409 Conflict`
- `uq_department_locations` → `409 Conflict`
- `uq_membership_history_current`, `ex_mh_no_overlap` (`23P01`) → `409 Conflict`
Unknown `DataIntegrityViolationException`s continue returning generic `500` with correlation ID and zero SQL leakage.
