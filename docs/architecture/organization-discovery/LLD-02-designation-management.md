# LLD-02 — Designation Management & Employee-Designation Association

- **Document ID:** `LLD-02`
- **Title:** Designation Management & Employee-Designation Association
- **Version:** `1.5`
- **Status:** `PROPOSED FOR FINAL PRODUCT OWNER APPROVAL`
- **Task Type:** Low-Level Design Specification (Documentation Only — No Implementation)
- **Primary HLD Baseline:** [15-target-hld-specification.md](file:///E:/Nexora%20v.1/docs/architecture/organization-discovery/15-target-hld-specification.md) (Version `2.0`)
- **Predecessor:** [LLD-01-authentication-identity-authorization.md](file:///E:/Nexora%20v.1/docs/architecture/organization-discovery/LLD-01-authentication-identity-authorization.md) (Version `3.0`)
- **Binding Product Owner Decisions:** `PO-DEC-01`, `PO-DEC-02`, `PO-DEC-03`, `PO-DEC-04`, `PO-DEC-05`

> **Classification Legend:**  
> - `[EXISTING & VERIFIED]` — Confirmed in repository source/migrations (`V1`–`V16`).  
> - `[PROPOSED]` — Target LLD-02 v1.5 design pending final Product Owner approval before implementation (not yet implemented or executed against PostgreSQL 16).

---

## Version History

| Version | Status | Summary of Changes |
|---|---|---|
| `1.0` | Superseded | Initial LLD-02 draft for Designation Management. |
| `1.1` | Superseded | Resolved module ownership, `ACTIVE → ARCHIVED` lifecycle, `designation_enabled` availability semantics, `V14`-aligned FKs, and Core Config audit fields. |
| `1.2` | Superseded | Clarified `modules/organization` ownership, narrow DTO port, `tenant_id`-only designation tables, Core Config versioning, `invitedUser.id` `changed_by`, and `V17`/`V18` split. |
| `1.3` | Superseded | Resolved lock-ordering contradiction via two-stage `EmployeeDesignationPort`, clarified never-assigned vs. cleared history states, documented `btree_gist` requirements, fixed disabled-mode invitation/reactivation, and unified Core Config versioning. |
| `1.4` | Superseded | Extended mandatory `Designation` `FOR UPDATE` locking to invitation creation and two-stage `Invitation`↔`Designation` lock order; standardized `effectiveNow` monotonicity; added duplicate-event guard; restricted `23P01`/`409` mapping to named constraints. |
| `1.5` | `PROPOSED FOR FINAL PRODUCT OWNER APPROVAL` | Extended global lock order to `OrganizationSettings → Designation rows (ascending UUID) → Invitation row → TenantUser row` to prevent feature-disable races; documented per-path required vs. omitted locks, `READ COMMITTED` serialization, and lock release at transaction end; clarified transaction-scoped `TransactionSynchronizationManager` event deduplication without cross-transaction leakage. |

---

## 1. Revised Domain, Module Boundaries & Port Contracts

### Repository-Verified Ownership `[EXISTING & VERIFIED]`
- **`modules/organization`** (`com.flownexus.modules.organization`): owns `Department`, `Team`, `MembershipHistory`, `Invitation`, `OrganizationSettings`, `OrganizationStructureService`, `InvitationService`, and `EmployeeLifecycleService`.
- **`modules/identity`** (`com.flownexus.modules.identity`): owns `TenantUser`, `Role`, `Permission`, `TenantUserRole`, `TenantUserRoleScope`, and `IdentityUserService`.
- **ArchUnit (`ModuleBoundaryTest.java`):** Modules must not access other modules' `.infrastructure..` packages, and `sharedkernel` has zero dependencies on `modules..` or `org.springframework.data.jpa..`.

### Proposed Designation Ownership & Two-Stage Application Port `[PROPOSED]`
- `modules/organization` owns `Designation`, `DesignationStatus`, `EmployeeDesignationHistory`, `DesignationRepository`, `EmployeeDesignationHistoryRepository`, `DesignationService`, and `DesignationController`.
- `modules/identity` owns `TenantUser.designationId` (nullable raw `UUID`, no JPA `@ManyToOne` to `Designation`, zero `organization` imports).
- **Narrow Port (`EmployeeDesignationPort` in `sharedkernel`, implemented by `IdentityUserService`):** Uses immutable DTO `EmployeeDesignationSnapshot(UUID userId, UUID tenantId, UUID primaryDepartmentId, UUID currentDesignationId, boolean active)` — never exposes `TenantUser` JPA entities:
  1. `Optional<EmployeeDesignationSnapshot> readEmployeeDesignationSnapshot(UUID tenantId, UUID userId)` — non-locking read used in Stage 1 to discover `currentDesignationId` before acquiring any `Designation` locks.
  2. `EmployeeDesignationSnapshot lockEmployeeForDesignationUpdate(UUID tenantId, UUID userId)` — acquires `PESSIMISTIC_WRITE` (`FOR UPDATE`) on `TenantUser` in Stage 4.
  3. `void applyDesignationPointer(UUID tenantId, UUID userId, UUID newDesignationId, Instant now)` — updates `tenant_users.designation_id` inside the active `@Transactional` boundary.
  4. `boolean existsActiveEmployeeWithDesignation(UUID tenantId, UUID designationId)` — checks `ACTIVE` `tenant_users` holding `designationId`.

### Transaction Ownership `[PROPOSED]`
`modules/organization` owns the `@Transactional` boundary for every designation mutation (`DesignationService.assignEmployeeDesignation`, `DesignationService.archiveDesignation`, `InvitationService.acceptInvitation`, `EmployeeLifecycleService.reactivate`), ensuring `tenant_users.designation_id` and `employee_designation_history` commit or roll back atomically.

---

## 2. Role, Permission, and Employee Category Separation (`PO-DEC-05`) `[PROPOSED]`

| Concept | Domain Entity | Purpose | Grants Permissions / JWT Claims? |
|---|---|---|---|
| **Designation** | `Designation` (`modules/organization`) | Organizational job title / rank metadata. | **NO — NEVER.** |
| **Role** | `Role` (`modules/identity`) | RBAC privilege bundle (`ROLE_TENANT_ORG_ADMIN`, custom roles). | **YES** (via `role_permissions` + `tenant_user_role_scopes`). |
| **Employee Category** | Future domain entity | Employment classification (Full-Time, Contractor, Intern). | **NO.** |

---

## 3. Tenant & Organization Identity Precision

- In `V1__phase1_tenant_identity_audit.sql:21-28` `[EXISTING & VERIFIED]`, `organizations` has `id UUID PRIMARY KEY` and `tenant_id UUID NOT NULL UNIQUE` (1:1).
- `designations` and `employee_designation_history` store `tenant_id UUID NOT NULL REFERENCES organizations (tenant_id)` only (matching `membership_history` in `V2` and `tenant_user_role_scopes` in `V14`), eliminating redundant `organization_id` drift.
- `V14` `[EXISTING & VERIFIED]` already provides `uq_tenant_users_tenant_id UNIQUE (tenant_id, id)`; `V17` `[PROPOSED]` adds `uq_designations_tenant_id UNIQUE (tenant_id, id)`. All composite FKs use `(tenant_id, <fk_col>)`.

---

## 4. Unified Two-Stage Global Lock Ordering `[PROPOSED]`

Every designation and feature-toggle mutation path follows one **complete, cycle-free global lock order**:

`OrganizationSettings → Designation rows (ascending UUID) → Invitation row → TenantUser row`

1. **Non-Locking Read:** For employee updates, call `readEmployeeDesignationSnapshot(tenantId, userId)` to obtain `observedDesignationId` without acquiring the `TenantUser` write lock. For `acceptInvitation`, read `Invitation` (`designationId`) without a write lock.
2. **Lock OrganizationSettings (when feature-dependent):** Acquire `PESSIMISTIC_WRITE` (`FOR UPDATE`) on `OrganizationSettings` and validate `designation_enabled == true` (and `isInvitationsAllowed()` where applicable) **before** locking designations or employees.
3. **Collect, Sort & Lock Designations:** Collect `observedDesignationId` and `targetDesignationId` (when non-null), deduplicate, sort ascending by `UUID` (`UUID::compareTo`), and acquire `FOR UPDATE` via `DesignationRepository.findByTenantIdAndIdForUpdate` before validating `status == ACTIVE`.
4. **Lock Invitation (if applicable):** Acquire `FOR UPDATE` on `Invitation` and revalidate `status == PENDING` and `designationId` unchanged.
5. **Lock Employee (if applicable):** Acquire `FOR UPDATE` on `TenantUser` via `lockEmployeeForDesignationUpdate(tenantId, userId)`.
6. **Revalidate & Abort on Concurrent Change:** If `!Objects.equals(observedDesignationId, lockedSnapshot.currentDesignationId())`, throw `IllegalStateException` (`409 Conflict`: `"Employee designation changed concurrently; retry request"`).
7. **Atomic Update:** Execute `applyDesignationPointer(...)` and update `employee_designation_history` atomically.

### Per-Path Lock Matrix & Feature-Disable Race Prevention
- **Toggle `designation_enabled` / Core Config Mutations:** Locks `OrganizationSettings` (`FOR UPDATE`) only; `Designation`, `Invitation`, and `TenantUser` locks are safely omitted. Serializes against all concurrent operations that depend on `designation_enabled == true`.
- **Designation CRUD & Archive (`create`, `update`, `archive`):** Locks `OrganizationSettings` (`FOR UPDATE`, checks `designation_enabled == true` and handles Core Config invalidation) → locks `Designation` (`FOR UPDATE`). `Invitation` and `TenantUser` write locks are omitted (`archive` checks active users and pending invitations while holding the `Designation` lock).
- **Employee Assignment / Change (`targetDesignationId != null`):** Non-locking `TenantUser` read → `OrganizationSettings` (`FOR UPDATE`, checks `designation_enabled == true`) → `Designation` (`FOR UPDATE`, sorted) → `TenantUser` (`FOR UPDATE`) → revalidate → update. (`Invitation` omitted.)
- **Employee Clearing (`targetDesignationId == null`):** Non-locking `TenantUser` read → `OrganizationSettings` lock safely omitted (clearing is always permitted even when disabled) → `observedDesignationId` (`FOR UPDATE` if non-null) → `TenantUser` (`FOR UPDATE`) → revalidate → clear. (`Invitation` omitted.)
- **Invitation Creation (`invite` with non-null `designationId`):** `OrganizationSettings` (`FOR UPDATE`, checks `designation_enabled == true` and `isInvitationsAllowed()`) → `Designation` (`FOR UPDATE`, checks `ACTIVE`) → `Invitation` (`FOR UPDATE` on prior pending / insert new). (`TenantUser` omitted.)
- **Invitation Acceptance (`acceptInvitation`):** Non-locking `Invitation` read → if `designationId != null`: `OrganizationSettings` (`FOR UPDATE`, checks `designation_enabled == true`) → `Designation` (`FOR UPDATE`, checks `ACTIVE`) → `Invitation` (`FOR UPDATE`, revalidates `PENDING` & `designationId`) → insert `TenantUser` + history. (If `designationId == null`, `OrganizationSettings` and `Designation` locks are omitted.)
- **Employee Reactivation (`reactivate`):** Non-locking `TenantUser` read → if new non-null `targetDesignationId` is supplied: `OrganizationSettings` (`FOR UPDATE`, checks `designation_enabled == true`) → `Designation` (`FOR UPDATE`, sorted) → `TenantUser` (`FOR UPDATE`) → revalidate → reactivate. (When `designation_enabled == false`, preserving an existing `designation_id` or clearing an `ARCHIVED` designation omits `OrganizationSettings` `FOR UPDATE` safely.)
- **Isolation & Lock Release:** Under PostgreSQL `READ COMMITTED`, `SELECT ... FOR UPDATE` waits for any concurrent `OrganizationSettings` or `Designation` writer to commit and re-reads the committed state. All locks are held until transaction commit or rollback and released automatically at transaction completion. Because every path strictly follows `OrganizationSettings → Designation → Invitation → TenantUser`, no lock-order inversion or cycle is possible.

---

## 5. Designation Lifecycle & Disabled-Mode Behavior `[PROPOSED]`

### Lifecycle (`ACTIVE → ARCHIVED`)
- `ACTIVE → ARCHIVED` is **terminal** in V1. `code` is immutable, uppercase-normalized, and never reused (`UNIQUE (tenant_id, code)`). Historical references remain valid.

### Optional Availability (`designation_enabled`)
`organization_settings.designation_enabled` (`BOOLEAN NOT NULL DEFAULT FALSE`) controls feature availability, **not** mandatory employee assignment:
- **Disabled (`false`):** Designation CRUD, `PUT /api/employees/{userId}/designation`, and creating invitations with non-null `designationId` return `409 Conflict`. Read endpoints (`GET /api/designations`, `GET /api/employees/{userId}/designation-history`) remain accessible; existing assignments and history remain intact.
- **Invitation Acceptance when Disabled:** At `acceptInvitation`, revalidate:
  1. Organization is `ACTIVE`.
  2. If `invitation.designationId != null`, `settings.isDesignationEnabled()` **must** be `true` (`409 Conflict` if `false` — never silently discard a stale designation).
  3. `Designation` belongs to `invitation.tenantId` and has `status == ACTIVE` (`409 Conflict` if `ARCHIVED`).
- **Reactivation when Disabled:** Existing `designation_id` (including `NULL`) is preserved untouched. Supplying a new non-null `designationId` while `designation_enabled == false` returns `409 Conflict`. If the employee's prior `designation_id` was `ARCHIVED` while `designation_enabled == false`, clearing it (`clearDesignation = true`) is permitted so reactivation is not blocked.

---

## 6. History States, Interval Precision & Audit Actor `[PROPOSED]`

### Explicit State Distinction
- **Never Assigned:** `tenant_users.designation_id IS NULL` **and** zero rows in `employee_designation_history` for `(tenant_id, user_id)`.
- **Explicitly Cleared:** `tenant_users.designation_id IS NULL` **and** one open row (`valid_to IS NULL`) in `employee_designation_history` with `designation_id IS NULL`.

### Timestamp Precision, Monotonicity & Consistency
- **Precision:** `truncatedNow = Instant.now().truncatedTo(ChronoUnit.MICROS)` to match PostgreSQL `TIMESTAMPTZ` microsecond precision.
- **Monotonic Calculation:** Calculated **once** per history transition (assignment, change, clearing, and reactivation):
  `effectiveNow = max(truncatedNow, previous.validFrom + 1 microsecond)`
- **Half-Open Intervals `[valid_from, valid_to)`:** The same `effectiveNow` closes the previous open row (`valid_to = effectiveNow`) and opens the next row (`valid_from = effectiveNow`), guaranteeing strict `valid_to > valid_from` and preventing zero-length or overlapping intervals.
- **Pointer-History Consistency:** For every `TenantUser`, `tenant_users.designation_id` equals the `designation_id` of the unique `employee_designation_history` row where `valid_to IS NULL` (or both are absent/null if never assigned).

### Audit Actor (`changed_by`) & Payloads
- **Assignment / Change / Clearing / Reactivation:** `changed_by = actor.actorId()` (from `TenantContext`).
- **Invitation Acceptance:** `changed_by = invitedUser.getId()` (the accepting employee — never `invitation.invitedBy`), with `invitedBy` recorded in `metadataJson`.
- **Audit Events:** `DESIGNATION_CREATED`, `DESIGNATION_UPDATED`, `DESIGNATION_ARCHIVED`, `EMPLOYEE_DESIGNATION_ASSIGNED`, `EMPLOYEE_DESIGNATION_CHANGED`, `EMPLOYEE_DESIGNATION_CLEARED`, `CORE_CONFIG_APPROVAL_INVALIDATED`.

---

## 7. Core Configuration Atomic Versioning & Invalidation `[PROPOSED]`

- **Single Atomic Mechanism:** Every configuration-affecting mutation (`updateCoreConfiguration`, `submitCoreConfiguration`, `approveCoreConfiguration`, `rejectCoreConfiguration`, `updateSettings(designationEnabled)`, and `onCoreSecurityConfigChanged` / `invalidateCoreApprovalIfNeeded`) acquires `PESSIMISTIC_WRITE` (`FOR UPDATE`) on `organization_settings` (backed by JPA `@Version` as a secondary guard).
- **Version Fields:** `core_config_version` (`BIGINT NOT NULL DEFAULT 1`), `core_config_submitted_version` (`BIGINT`), `core_config_approved_version` (`BIGINT`), `core_config_invalidation_reason` (`VARCHAR(500)`).
- **Rules:**
  - Every config-affecting mutation increments `core_config_version += 1`.
  - `submit` sets `coreConfigStatus = PENDING_APPROVAL` and `submittedVersion = currentVersion`.
  - `approve` requires `coreConfigStatus == PENDING_APPROVAL`, `allCoreAreasConfigured == true`, and `submittedVersion != null && submittedVersion.equals(currentVersion)` (`409 Conflict` on stale submission); sets `approvedVersion = currentVersion`, `approvedBy = actor.actorId()`, `approvedAt = now` (`PO-DEC-04` self-approval preserved and audited).
  - Post-approval or post-submission invalidation increments `core_config_version`, clears `submittedVersion`/`approvedVersion`/`approvedBy`/`approvedAt`, sets `invalidationReason`, and transitions `APPROVED` → `PENDING_APPROVAL` (requiring **mandatory resubmission** via `submit` before re-approval).
- **`designation_enabled` Classification:** `designation_enabled` is explicitly classified as a **Core Configuration-affecting setting** for versioning purposes. Mutating `designation_enabled` via `PATCH /api/organization/settings` locks `organization_settings` (`FOR UPDATE`), increments `core_config_version`, and invalidates any current submission or approval (`APPROVED` / `PENDING_APPROVAL` → `PENDING_APPROVAL` or `NOT_STARTED` requiring resubmission).
- **`CoreSecurityConfigChangedEvent` Contract:**
  - Published **only** after an actual configuration-affecting mutation (never on no-op updates or routine employee designation assignments/clears).
  - The listener executes **synchronously in the same database transaction** (`@EventListener`, never `@Async` or `AFTER_COMMIT`), so a failed transaction rolls back both the mutation and the invalidation atomically.
  - The listener acquires `organization_settings FOR UPDATE` and executes the identical `core_config_version` increment and invalidation protocol.
  - **Transaction-Scoped Duplicate-Event Guard:** Each logical mutation generates one stable `eventId` (`UUID`) for `CoreSecurityConfigChangedEvent`. The listener tracks processed `eventId`s in a `Set<UUID>` bound to the active transaction via `TransactionSynchronizationManager.bindResource(...)` and cleared in `TransactionSynchronization.afterCompletion(...)`:
    - Duplicate delivery of the same `eventId` within the same transaction is ignored (cannot increment `core_config_version` twice).
    - Independent transactions maintain independent deduplication sets; state never leaks across transactions or threads.
    - Listener failure throws within the same transaction, rolling back both the configuration mutation and the invalidation atomically.
  - Future master-data operations publish `CoreSecurityConfigChangedEvent` to reuse this same locked invalidation path.

---

## 8. API Contracts, Authorization & PostgreSQL 16 Migration (`V17` + `V18`) `[PROPOSED]`

- **Authorization:** Tenant ID strictly from `TenantContext`. Cross-tenant IDs return `404`. Dept Manager assignment/history requires both `DEPT_EMPLOYEE_MANAGE` and active `TenantUserRoleScope` on the target employee's `primaryDepartmentId` (never `primaryDepartmentId` on the manager). Deactivated employees return `409` on assignment.
- **Endpoints:** `GET /api/designations` (default `ACTIVE`, `?includeArchived=true`, `page=0`, `size=50`, max `100`, sort `levelOrder ASC, name ASC, id ASC`), `POST /api/designations`, `PATCH /api/designations/{id}`, `POST /api/designations/{id}/archive`, `PUT /api/employees/{userId}/designation`, `GET /api/employees/{userId}/designation-history` (`page=0`, `size=20`, max `100`, sort `validFrom DESC, id DESC`), plus existing `PATCH /api/organization/settings` and `POST /api/departments/{deptId}/invitations`.

### PostgreSQL 16 Exclusion Constraint (`V18__designation_pg_constraints.sql`)
```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE UNIQUE INDEX uq_designations_tenant_name_ci
    ON designations (tenant_id, LOWER(name));

ALTER TABLE designations
    ADD CONSTRAINT chk_designations_code_format
    CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$');

CREATE UNIQUE INDEX uq_emp_desig_history_current
    ON employee_designation_history (tenant_id, user_id)
    WHERE valid_to IS NULL;

ALTER TABLE employee_designation_history
    ADD CONSTRAINT ex_edh_no_overlap
    EXCLUDE USING gist (
        tenant_id WITH =,
        user_id WITH =,
        tstzrange(valid_from, COALESCE(valid_to, 'infinity'::timestamptz), '[)') WITH &&
    );
```
- **Privileges & Availability:** `btree_gist` is standard in PostgreSQL 16 `contrib`; `CREATE EXTENSION` requires schema/database `CREATE` privilege (or pre-installation by DB owner in managed PostgreSQL).
- **Conflict Behavior & Named-Constraint Error Mapping:**
  - Map PostgreSQL SQLSTATE `23P01` (`exclusion_violation`) to `409 Conflict` **only** when the violated constraint is `ex_edh_no_overlap`.
  - Map known designation uniqueness conflicts (`uq_designations_tenant_code`, `uq_designations_tenant_name_ci`, `uq_emp_desig_history_current`) to `409 Conflict` using their specific constraint names.
  - Do **not** translate arbitrary `DataIntegrityViolationException` instances into `409`; unknown database integrity failures must follow the generic `500 Internal Server Error` handling path.
  - Never expose SQL statements, database internals, or raw constraint diagnostics to API clients; log full diagnostics server-side with `correlationId`.
- **Verification Status:** `V17` and `V18` are **proposed designs** and have **not** been written or executed; they must be validated through actual PostgreSQL 16 integration tests during implementation.

---

## 9. Implementation Phases & Traceability (`PO-DEC-01`–`PO-DEC-05`)

- **Phases:** Phase A (`V17` + `V18`, entities, `EmployeeDesignationPort`) → Phase B (`DesignationService`, `DesignationController`, `OrganizationSettings` atomic versioning) → Phase C (`InvitationService`, `EmployeeLifecycleService`, audit events, PostgreSQL 16 integration tests) → Phase D (Frontend UI + full verification).
- **Traceability:** Preserves `PO-DEC-01` (User ID login), `PO-DEC-02` (mandatory email verification), `PO-DEC-03` (Core Config gate), `PO-DEC-04` (audited Org Admin self-approval), and `PO-DEC-05` (independent, optional `Designation` separate from `Role` and Employee Category).
