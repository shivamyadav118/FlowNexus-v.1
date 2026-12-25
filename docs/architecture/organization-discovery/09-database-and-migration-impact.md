# 09 — Database and Migration Impact Analysis (Phase A Audit)

**Status:** Read-Only Analysis (No migrations created or modified)  
**Current Migration Head:** `V13__email_verification.sql` (`V1`–`V10`, `V12`, `V13` in `db/migration`; `V11` in `db/postgresql`)

---

## 1. Existing Schema Constraints & `NOT NULL` Audit

| Table (Migration) | Column(s) | Current Constraint | Impact on Dynamic / Flat Org Architecture |
|---|---|---|---|
| `organizations` (`V1`, `V9`, `V12`) | `id`, `tenant_id` (`UNIQUE`), `org_code` (`UNIQUE`), `status` | `NOT NULL` | `SUPPORTED` — Already supports `PENDING_ACTIVATION`, `ACTIVE`, `SUSPENDED`. |
| `tenant_users` (`V1`, `V9`, `V13`) | `primary_department_id`, `primary_team_id` | **Nullable** (`UUID`) | `SUPPORTED` for flat orgs, but single-valued (no multi-unit join table). |
| `invitations` (`V2`:50-66) | `department_id`, `team_id` | **`NOT NULL`** FKs (`departments(id)`, `teams(id)`) | **`CONFLICT`** — Blocks flat/departmentless org invitations. PostgreSQL `NOT NULL` cannot be relaxed in Java alone; requires future `ALTER TABLE invitations ALTER COLUMN department_id DROP NOT NULL` + `team_id DROP NOT NULL` (`OD-1`). |
| `membership_history` (`V2`:37-46) | `department_id`, `team_id` | **`NOT NULL`** FKs (`departments(id)`, `teams(id)`) | **`CONFLICT`** — `InvitationService.acceptInvitation()` (lines 163–167) unconditionally inserts a `MembershipHistory` row. If `department_id`/`team_id` are null, `acceptInvitation()` must skip `MembershipHistory` or `membership_history` must allow nullable FKs. |
| `workflow_tasks` (`V4`:35-52) | `target_department_id`, `target_role_code` | **Nullable** (`UUID`, `VARCHAR(100)`) | `SUPPORTED` — Already nullable in DDL and handled by `WorkflowRuntimeService`. |
| `roles` (`V9`–`V11`) | `scope`, `tenant_id`, `code` | `chk_platform_role_no_tenant`, `chk_role_org_tenant_match`, `NULLS NOT DISTINCT` unique index | `SUPPORTED` — Preserved as-is; custom tenant roles fit cleanly. |
| `tenant_user_roles` (`V1`, `V9`) | `department_id` | Nullable `UUID` (no `scope_type`, `team_id`, `branch_id`, `business_unit_id`) | `PARTIALLY_SUPPORTED` — Future migration needed for extensible scope attributes. |
| `attachments` (`V6`:68-81) | `instance_id` | **`NOT NULL`** FK (`workflow_instances(id) ON DELETE CASCADE`) | **`CONFLICT`** — Cannot store organization-level policy documents that belong to a Discovery Session rather than a `WorkflowInstance`. |

---

## 2. Proposed Additive Tables (Future Migrations — Not Created Here)

1. **Optional Org Structures & Designations:**
   - `business_units` (`id`, `tenant_id`, `organization_id`, `code`, `name`, `status`, `created_at`, `updated_at`)
   - `branches` (`id`, `tenant_id`, `organization_id`, `code`, `name`, `country`, `city`, `timezone`, `status`, `created_at`, `updated_at`)
   - `employee_categories` (`id`, `tenant_id`, `organization_id`, `code`, `name`, `status`)
   - `designations` (`id`, `tenant_id`, `organization_id`, `code`, `title`, `category_id`, `default_department_id`, `is_people_manager`, `status`)
   - `department_relationships` (`id`, `tenant_id`, `source_department_id`, `target_department_id`, `relationship_type`, `criticality`, `is_mandatory`, `description`)
   - `departments` extensions: nullable `business_unit_id`, `branch_id`, `head_user_id`; `teams` extension: nullable `lead_user_id`.
2. **Discovery, Blueprints & Configuration Versioning:**
   - `discovery_sessions`, `discovery_answers`, `discovery_documents` (separate from `attachments`), `blueprint_analysis_jobs`, `architecture_blueprints`, `configuration_versions` (`track`: `CORE` | `OPERATIONAL`, `status`: `NOT_STARTED`..`APPROVED`, `configuration_origin`: `ADMIN_APPROVED` | `LEGACY_GRANDFATHERED` | `AI_PROPOSED`).

---

## 3. Historical Data Preservation & Safe Backfill (`OD-5`)

- Existing `ACTIVE` organizations from `V1`–`V13` that already have rows in `departments` or `tenant_users` must be backfilled with `CORE` status `APPROVED` and `configuration_origin = 'LEGACY_GRANDFATHERED'` (`source = 'MIGRATION_BACKFILL'`).
- `PENDING_ACTIVATION` organizations must **never** be backfilled as `LEGACY_GRANDFATHERED`; they start in `NOT_STARTED` upon activation.
- All migrations must maintain H2 PostgreSQL-mode compatibility for the test suite (or isolate PostgreSQL-specific syntax into `classpath:db/postgresql` like `V11`).
