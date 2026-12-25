# LLD-03 — Authorization Design (Hybrid RBAC & Exact-ID Scopes)

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Authoritative PO Decisions:** **OS-DEC-06**, **OS-DEC-08**
- **Existing Baseline:** [AuthorizationScopeEvaluator.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/modules/identity/application/AuthorizationScopeEvaluator.java), [ResourceTargetDescriptor.java](file:///E:/Nexora%20v.1/apps/api/src/main/java/com/flownexus/sharedkernel/security/ResourceTargetDescriptor.java), [V14__authorization_security_remediation.sql](file:///E:/Nexora%20v.1/apps/api/src/main/resources/db/migration/V14__authorization_security_remediation.sql)

---

## 1. Core Authorization Principles

1. **Membership ≠ Authorization:** Being assigned to a `BusinessUnit`, `Branch`, `Location`, `Department`, or `Team` never grants any role or permission.
2. **Five-Gate Evaluation:** Every protected action is evaluated fail-closed by:
   1. **Tenant boundary** (`TenantContext.requireTenantPrincipal()`, `tenantId` match)
   2. **Permission** (from active role assignments)
   3. **Explicit role assignment** (`TenantUserRole`)
   4. **Exact assignment scope** (`TenantUserRoleScope` with `scope_status = 'ACTIVE'`)
   5. **Resource access** (`ResourceTargetDescriptor` matching target IDs)
3. **No Implicit Downward Inheritance (OS-DEC-08):**
   - A `BUSINESS_UNIT` scope **only** matches targets whose `businessUnitId` equals `scope.businessUnitId`. It does **not** automatically authorize access to child `Department` or `Team` targets unless `target.businessUnitId()` is explicitly populated for a BU-scoped operation AND the actor holds the required permission, OR the actor also holds a `DEPARTMENT`/`TEAM`/`ORGANIZATION` scope.
   - Same rule applies to `BRANCH` and `LOCATION` scopes: exact-ID match only (`scope.branchId.equals(target.branchId)`, `scope.locationId.equals(target.locationId)`).

---

## 2. Backing `BUSINESS_UNIT`, `BRANCH`, and `LOCATION` Scopes

In `V14`, `tenant_user_role_scopes` already defines `business_unit_id`, `branch_id`, and `location_id` columns, and `AuthorizationScopeEvaluator.scopeMatchesTarget` already evaluates:
- `case BUSINESS_UNIT -> scope.getBusinessUnitId() != null && scope.getBusinessUnitId().equals(target.businessUnitId());`
- `case BRANCH -> scope.getBranchId() != null && scope.getBranchId().equals(target.branchId());`
- `case LOCATION -> scope.getLocationId() != null && scope.getLocationId().equals(target.locationId());`

### LLD-03 Additions
1. **Database FK Integrity (`V19`):** Add composite `(tenant_id, business_unit_id)`, `(tenant_id, branch_id)`, and `(tenant_id, location_id)` FKs on `tenant_user_role_scopes` referencing `business_units`, `branches`, and `locations`.
2. **ResourceTargetDescriptor Factory Methods:** Add:
   - `forBusinessUnit(UUID tenantId, UUID businessUnitId)`
   - `forBranch(UUID tenantId, UUID branchId)`
   - `forLocation(UUID tenantId, UUID locationId)`
   - `forStructureTarget(UUID tenantId, UUID buId, UUID branchId, UUID locationId, UUID deptId, UUID teamId)` (populates only the relevant exact target fields for exact-ID scope matching).
3. **Scope Assignment Validation:** When an Organization Admin grants a `BUSINESS_UNIT`, `BRANCH`, or `LOCATION` scope, validate that the referenced unit exists in the authenticated `tenantId` and is `ACTIVE`.

---

## 3. Role-to-Endpoint Matrix

| Operation | Required Authority / Scope |
|---|---|
| List `BusinessUnits`, `Branches`, `Locations`, `Departments`, `Teams` | `SCOPE_TENANT` (read-only tenant catalog; archived filtered by `?includeArchived=false` default) |
| Create / Update / Archive `BusinessUnit`, `Branch`, `Location`, `Department`, `Team`, `DepartmentLocation` | `SCOPE_TENANT` + `TENANT_ORG_ADMIN` |
| Rename `Department` | `SCOPE_TENANT` + (`ORG_EMPLOYEE_MANAGE` or `DEPT_EMPLOYEE_MANAGE` scoped to that department) |
| Transfer Employee (`POST /api/employees/{id}/transfer`) | `SCOPE_TENANT` + `TENANT_ORG_ADMIN` (or if Dept Manager transfer is enabled, must hold `DEPT_EMPLOYEE_MANAGE` on **both** source and destination departments — recommended: `TENANT_ORG_ADMIN` only unless PO approves cross-dept manager transfers) |
| Read `MembershipHistory` | `TENANT_ORG_ADMIN`, `DEPT_EMPLOYEE_MANAGE` scoped to employee's current department, or self (`userId == actorId`) |

---

## 4. Transfer & Restructure Security Rules (OS-DEC-06)

- **Automatic Scope Revocation on Transfer:** Moving an employee between departments/teams/locations automatically transitions all `ACTIVE` `TenantUserRoleScope` rows for that user where `scopeType != ORGANIZATION` to `REVOKED` (with `reason = "EMPLOYEE_TRANSFERRED"`, audit-logged).
- **Organization-Wide Grants:** `ORGANIZATION`-scoped grants (such as `TENANT_ORG_ADMIN` if held) remain intact unless explicitly revoked by an admin.
- **No Auto-Grant:** Destination department/team/BU/location membership never auto-creates any role or scope.
- **Restructuring:** Reassigning a `Department` from one `BusinessUnit` to another (or `Location` to another `Branch`) never widens or copies `tenant_user_role_scopes`.
