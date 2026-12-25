# LLD-03 — Transaction & Concurrency Design

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **LLD-02 Compatibility:** Extends LLD-02 v1.5 global lock order without altering the relative order of `OrganizationSettings`, `Designation`, `Invitation`, or `TenantUser`.

---

## 1. Unified Global Lock Order

Every multi-entity `@Transactional` write operation in `modules/organization` and `modules/identity` MUST acquire `PESSIMISTIC_WRITE` (`FOR UPDATE`) locks strictly in this order:

1. `OrganizationSettings` (by `tenantId`)
2. `BusinessUnit` rows (ascending `UUID`)
3. `Branch` rows (ascending `UUID`)
4. `Location` rows (ascending `UUID`)
5. `Department` rows (ascending `UUID`)
6. `Team` rows (ascending `UUID`)
7. `Designation` rows (ascending `UUID`)
8. `Invitation` rows (ascending `UUID`)
9. `TenantUser` rows (ascending `UUID`)

No path may acquire an earlier lock after a later lock (zero lock-order inversion cycles).

---

## 2. Operation-by-Operation Lock Matrix

| Operation | Locks Acquired (In Order) | Why |
|---|---|---|
| Create/Update `BusinessUnit` / `Branch` / `Location` / `Department` / `Team` | `OrganizationSettings` → parent unit (if any) → target unit (if update) | Serializes Core Config version increment/invalidation (`CoreSecurityConfigChangedEvent`) and validates parent is `ACTIVE`. |
| Archive `BusinessUnit` / `Branch` / `Location` / `Department` / `Team` | `OrganizationSettings` → target unit `FOR UPDATE` (and child/parent checks) | Prevents concurrent child creation, employee transfer, or invitation creation referencing the unit being archived. |
| Invite Employee (`invite`) | `OrganizationSettings` → `Department` → `Team` → `Designation` (if set) | Guarantees neither department, team, nor designation is archived concurrently before persisting `Invitation`. |
| Accept Invitation (`acceptInvitation`) | `OrganizationSettings` → `Department` → `Team` → `Designation` (if set) → `Invitation` (`InvitationLockHeader` pre-read) | Prevents accepting an invitation targeting a newly archived unit or stale/cancelled invitation (uses non-entity projection pre-read to avoid Hibernate 1st-level cache staleness). |
| Transfer Employee (`transfer`) | `OrganizationSettings` → dest `BusinessUnit` → dest `Branch` → dest `Location` → `(srcDept, destDept)` sorted UUID → `(srcTeam, destTeam)` sorted UUID → `TenantUser` | Prevents concurrent archive-vs-transfer races and concurrent double-transfers on the same employee. |

---

## 3. Hibernate Flush-Order & History Monotonicity

- **Closing History Before Inserting:** Just like LLD-02 (`DesignationService` & `EmployeeLifecycleService`), closing an open `MembershipHistory` row MUST call **`membershipHistoryRepository.saveAndFlush(open)`** before inserting the next open row, preventing PostgreSQL `uq_membership_history_current` (`23505`) violations caused by Hibernate's `INSERT`-before-`UPDATE` flush order.
- **Monotonic Timestamps:** `effectiveNow = MembershipHistory.computeEffectiveNow(Instant.now(), previous.validFrom)` truncates to PostgreSQL microseconds and ensures `valid_to > valid_from`, preventing `ex_mh_no_overlap` (`23P01`) exclusion errors.
- **Core Configuration Invalidation:** Structural mutations publish `CoreSecurityConfigChangedEvent(UUID eventId, ...)` synchronously in the same transaction; `OrganizationStructureService` uses `TransactionSynchronizationManager` transaction-scoped deduplication so `core_config_version` increments at most once per logical mutation and rolls back atomically on failure.
