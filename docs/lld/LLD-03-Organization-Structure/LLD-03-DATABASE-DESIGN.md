# LLD-03 — Database Design (`V19` & `V20` Proposed Forward-Only Migrations)

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Baseline:** Flyway `V1–V18` (strictly untouched; new migrations start at `V19` in `classpath:db/migration` and `V20` in `classpath:db/postgresql`).

---

## 1. Entity-Relationship Diagram (Target LLD-03)

```mermaid
erDiagram
    ORGANIZATIONS ||--o{ BUSINESS_UNITS : "0..*"
    ORGANIZATIONS ||--o{ BRANCHES : "0..*"
    ORGANIZATIONS ||--o{ LOCATIONS : "0..*"
    BRANCHES ||--o{ LOCATIONS : "0..* optional"
    ORGANIZATIONS ||--o{ DEPARTMENTS : "0..*"
    BUSINESS_UNITS ||--o{ DEPARTMENTS : "0..* optional"
    DEPARTMENTS ||--o{ TEAMS : "0..*"
    LOCATIONS ||--o{ TEAMS : "0..* optional"
    DEPARTMENTS ||--o{ DEPARTMENT_LOCATIONS : "M:N"
    LOCATIONS ||--o{ DEPARTMENT_LOCATIONS : "M:N"
    TENANT_USERS ||--o{ MEMBERSHIP_HISTORY : "[valid_from, valid_to)"
    TENANT_USER_ROLES ||--o{ TENANT_USER_ROLE_SCOPES : "backed by BU/Branch/Location FKs"
```

---

## 2. New Tables & Columns (`V19__organization_structure.sql` — H2 + PostgreSQL Compatible)

Every new tenant-owned table includes `id UUID PRIMARY KEY`, `tenant_id UUID NOT NULL REFERENCES organizations(tenant_id)`, `UNIQUE (tenant_id, id)`, `status VARCHAR(32) NOT NULL CHECK (status IN ('ACTIVE', 'ARCHIVED'))`, `archived_at`, `archived_by`, `archive_reason`, `created_at`, `updated_at`.

### 2.1 `business_units`
| Column | Type | Constraints |
|---|---|---|
| `id` | `UUID` | `PRIMARY KEY` |
| `tenant_id` | `UUID` | `NOT NULL REFERENCES organizations(tenant_id)` |
| `organization_id` | `UUID` | `NOT NULL REFERENCES organizations(id)` |
| `code` | `VARCHAR(64)` | `NOT NULL` |
| `name` | `VARCHAR(200)` | `NOT NULL` |
| `description` | `VARCHAR(500)` | `NULL` |
| `status` | `VARCHAR(32)` | `NOT NULL CHECK (status IN ('ACTIVE', 'ARCHIVED'))` |
| `archived_at`, `archived_by`, `archive_reason` | `TIMESTAMPTZ`, `UUID`, `VARCHAR(500)` | `NULL` |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL` |
- **Unique Constraints:** `uq_business_units_tenant_id (tenant_id, id)`, `uq_business_units_tenant_code (tenant_id, code)`.
- **Indexes:** `idx_business_units_tenant_status (tenant_id, status)`.

### 2.2 `branches`
Same structural columns as `business_units`:
- **Unique Constraints:** `uq_branches_tenant_id (tenant_id, id)`, `uq_branches_tenant_code (tenant_id, code)`.
- **Indexes:** `idx_branches_tenant_status (tenant_id, status)`.

### 2.3 `locations`
Same structural columns as `business_units`, plus:
- `branch_id UUID NULL` (per **OS-DEC-04**: nullable; location may belong directly to Organization or to a Branch)
- `address_line`, `city`, `state_region`, `country`, `timezone` (`VARCHAR`, optional metadata)
- **Composite FK:** `fk_locations_branch_tenant FOREIGN KEY (tenant_id, branch_id) REFERENCES branches(tenant_id, id)`
- **Unique Constraints:** `uq_locations_tenant_id (tenant_id, id)`, `uq_locations_tenant_code (tenant_id, code)`.
- **Indexes:** `idx_locations_tenant_status (tenant_id, status)`, `idx_locations_tenant_branch (tenant_id, branch_id)`.

### 2.4 `department_locations` (Join Table — OS-DEC-03)
| Column | Type | Constraints |
|---|---|---|
| `id` | `UUID` | `PRIMARY KEY` |
| `tenant_id` | `UUID` | `NOT NULL REFERENCES organizations(tenant_id)` |
| `department_id` | `UUID` | `NOT NULL` |
| `location_id` | `UUID` | `NOT NULL` |
| `created_at`, `created_by` | `TIMESTAMPTZ`, `UUID` | `NOT NULL` |
- **Composite FKs:**
  - `fk_dl_dept_tenant FOREIGN KEY (tenant_id, department_id) REFERENCES departments(tenant_id, id)`
  - `fk_dl_loc_tenant FOREIGN KEY (tenant_id, location_id) REFERENCES locations(tenant_id, id)`
- **Unique:** `uq_department_locations (tenant_id, department_id, location_id)`.

### 2.5 Extensions to Existing Tables (`V19`)
1. **`departments`:**
   - Add `business_unit_id UUID NULL` (per **OS-DEC-02**)
   - Add `archived_at TIMESTAMPTZ`, `archived_by UUID`, `archive_reason VARCHAR(500)`
   - Composite FK: `fk_departments_bu_tenant FOREIGN KEY (tenant_id, business_unit_id) REFERENCES business_units(tenant_id, id)`
   - Index: `idx_departments_tenant_bu (tenant_id, business_unit_id)`
2. **`teams`:**
   - Add `location_id UUID NULL` (per **OS-DEC-03**)
   - Add `archived_at TIMESTAMPTZ`, `archived_by UUID`, `archive_reason VARCHAR(500)`
   - Composite FK: `fk_teams_location_tenant FOREIGN KEY (tenant_id, location_id) REFERENCES locations(tenant_id, id)`
   - Composite FK hardening: `fk_teams_dept_tenant FOREIGN KEY (tenant_id, department_id) REFERENCES departments(tenant_id, id)`
3. **`tenant_users`:**
   - Add nullable `primary_business_unit_id UUID NULL`, `primary_branch_id UUID NULL`, `primary_location_id UUID NULL` (derived/validated against primary department/team or explicitly selected primary location within department's locations; raw UUIDs only in `modules/identity`, zero JPA entity relationships to `organization` module).
   - Composite FKs:
     - `fk_tu_bu_tenant FOREIGN KEY (tenant_id, primary_business_unit_id) REFERENCES business_units(tenant_id, id)`
     - `fk_tu_branch_tenant FOREIGN KEY (tenant_id, primary_branch_id) REFERENCES branches(tenant_id, id)`
     - `fk_tu_location_tenant FOREIGN KEY (tenant_id, primary_location_id) REFERENCES locations(tenant_id, id)`
4. **`membership_history`:**
   - Add nullable `business_unit_id UUID NULL`, `branch_id UUID NULL`, `location_id UUID NULL` (historical snapshot of the primary assignment at `[valid_from, valid_to)`).
   - Check constraint: `chk_mh_interval CHECK (valid_to IS NULL OR valid_to > valid_from)`.
   - Composite FKs: `(tenant_id, department_id)`, `(tenant_id, team_id)`, `(tenant_id, business_unit_id)`, `(tenant_id, branch_id)`, `(tenant_id, location_id)`.
5. **`tenant_user_role_scopes` (`V14` Back-Link FKs):**
   - Add composite FKs for the existing `V14` columns (after verifying no orphan non-null IDs exist):
     - `fk_turs_bu_tenant FOREIGN KEY (tenant_id, business_unit_id) REFERENCES business_units(tenant_id, id)`
     - `fk_turs_branch_tenant FOREIGN KEY (tenant_id, branch_id) REFERENCES branches(tenant_id, id)`
     - `fk_turs_location_tenant FOREIGN KEY (tenant_id, location_id) REFERENCES locations(tenant_id, id)`

---

## 3. PostgreSQL-Specific Constraints (`V20__organization_structure_pg_constraints.sql`)

Placed in `classpath:db/postgresql` (mirroring `V15` and `V18`):
1. **Case-Insensitive Name Uniqueness:**
   - `uq_business_units_tenant_name_ci ON business_units (tenant_id, LOWER(name))`
   - `uq_branches_tenant_name_ci ON branches (tenant_id, LOWER(name))`
   - `uq_locations_tenant_name_ci ON locations (tenant_id, LOWER(name))`
2. **Code Format Checks:**
   - `chk_business_units_code_format CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$')`
   - `chk_branches_code_format CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$')`
   - `chk_locations_code_format CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$')`
3. **`membership_history` Temporal Integrity (matching `V18` LLD-02):**
   - `uq_membership_history_current UNIQUE (tenant_id, user_id) WHERE valid_to IS NULL`
   - `ex_mh_no_overlap EXCLUDE USING gist (tenant_id WITH =, user_id WITH =, tstzrange(valid_from, COALESCE(valid_to, 'infinity'::timestamptz), '[)') WITH &&)`

---

## 4. Deletion Policy

Hard SQL `DELETE` on `business_units`, `branches`, `locations`, `departments`, `teams`, and `membership_history` is **prohibited** by application policy and prevented by composite FKs. Structural retirement uses `ACTIVE → ARCHIVED` soft-archival only.
