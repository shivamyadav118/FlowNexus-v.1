# LLD-03 — Employee Transfer Lifecycle

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Authoritative PO Decisions:** **OS-DEC-05**, **OS-DEC-06**, **OS-DEC-07**

---

## 1. Transfer Scope & Eligibility

- **Target:** `ACTIVE` `TenantUser` within the authenticated `tenantId` (cross-tenant → `404 Not Found`; `DEACTIVATED` user → `409 Conflict` — use Reactivation flow instead).
- **Destination Fields:**
  - `departmentId` (`UUID`, required, must be `ACTIVE` in tenant)
  - `teamId` (`UUID`, required, must be `ACTIVE` in tenant and belong to `departmentId`)
  - `locationId` (`UUID`, optional — if non-null, must be `ACTIVE` in tenant; if `department_locations` are configured for `departmentId`, `locationId` must be associated with `departmentId`)
  - `reason` (`String`, optional, max `500` chars)
- **Derived Context:**
  - `businessUnitId` = destination `Department.businessUnitId` (nullable)
  - `branchId` = destination `Location.branchId` (nullable if `locationId == null` or location has no branch)

---

## 2. Atomic 10-Step Transfer Execution (Single `@Transactional` Boundary)

1. **Pre-Read (Non-Locking):** Call `employeeMembershipPort.readSnapshot(tenantId, userId)` → verify employee exists (`404` if not) and `active == true` (`409` if deactivated).
2. **Acquire Locks in Global Order:**
   1. `OrganizationSettings` (`findByTenantIdForUpdate`)
   2. Destination `BusinessUnit` (if derived `buId != null`) `FOR UPDATE`
   3. Destination `Branch` (if derived `branchId != null`) `FOR UPDATE`
   4. Destination `Location` (if `locationId != null`) `FOR UPDATE`
   5. Source & Destination `Department` IDs sorted ascending UUID `FOR UPDATE`
   6. Source & Destination `Team` IDs sorted ascending UUID `FOR UPDATE`
   7. `TenantUser` (`employeeMembershipPort.lockEmployeeForTransfer(tenantId, userId)`) `FOR UPDATE`
3. **Post-Lock Revalidation:**
   - Re-verify `lockedSnapshot.active() == true` and optimistic/stale check against pre-read (`primaryDepartmentId`, `primaryTeamId`, `primaryLocationId` unchanged; else `409 Conflict`).
   - Verify destination `Department.isActive()`, `Team.isActive()`, `Team.departmentId.equals(departmentId)`, and if non-null, `Location.isActive()`, `Branch.isActive()`, `BusinessUnit.isActive()`.
   - If destination matches current `(departmentId, teamId, locationId)` identically → reject or return idempotently (`409` or no-op; recommended: `409 "Employee is already assigned to the target organizational unit"`).
4. **Compute Monotonic `effectiveNow`:**
   - Load open `MembershipHistory` (`validTo IS NULL`).
   - `effectiveNow = MembershipHistory.computeEffectiveNow(Instant.now(), openOpt.map(MembershipHistory::getValidFrom).orElse(null))` (microsecond-truncated, strictly `> previous.validFrom`).
5. **Close Previous Interval (`saveAndFlush`):**
   - If `openOpt.isPresent()`, call `open.close(effectiveNow)` and **`membershipHistoryRepository.saveAndFlush(open)`** BEFORE inserting the next row (prevents PostgreSQL `uq_membership_history_current` flush-order conflict).
6. **Create New History Interval:**
   - Save new `MembershipHistory(id, tenantId, userId, departmentId, teamId, buId, branchId, locationId, effectiveNow, actor.actorId(), reason)`.
7. **Update Primary Membership Pointers:**
   - `employeeMembershipPort.applyPrimaryMembership(tenantId, userId, departmentId, teamId, buId, branchId, locationId, effectiveNow)`.
8. **Revoke Old Scoped Non-Organization Role Grants (OS-DEC-06):**
   - `int revokedCount = employeeScopeRevocationPort.revokeNonOrgScopesForUser(tenantId, userId, actor.actorId(), "EMPLOYEE_TRANSFERRED", effectiveNow);`
   - `ORGANIZATION`-scoped grants remain untouched; **zero** destination scopes are auto-created.
9. **Record Audit Events:**
   - Record `EMPLOYEE_TRANSFERRED` (with previous & new dept/team/location summary) and, if `revokedCount > 0`, `ROLE_SCOPES_REVOKED_ON_TRANSFER`.
10. **Preserve Historical Context:**
    - Existing `WorkflowInstance`, `WorkflowTask`, `EmployeeDesignationHistory`, and `AuditEvent` records remain untouched.

---

## 3. Rollback & Error Handling

- Any validation failure, lock conflict, or DB constraint failure rolls back the entire transaction atomically: `TenantUser` pointers, `MembershipHistory`, and `TenantUserRoleScope` revocations all roll back together.
- Concurrent transfer + archive of destination unit serializes via `Department`/`Team`/`Location` `FOR UPDATE` locks: either transfer commits first (and archive sees active employee and fails with `409`), or archive commits first (and transfer sees `ARCHIVED` destination and fails with `409`).
