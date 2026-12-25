# FlowNexus — Flyway Checksum Mismatch Root Cause Investigation Report

**Date:** 2026-11-30  
**Workspace:** `E:\Nexora v.1`  
**Mode:** Strictly Read-Only Investigation (no migrations, configuration, source code, Git state, or database objects were modified)

---

## 1. Executive Summary

`mvn spring-boot:run` fails with `org.flywaydb.core.api.exception.FlywayValidateException` **not** because the workspace migration files (`V1`–`V12`) were edited after being applied, and **not** because of line-ending or encoding drift.

Instead, the application is connecting to the **wrong PostgreSQL instance/database**:
- The local Windows service `postgresql-x64-18` (PostgreSQL 18) is listening on `localhost:5432` and hosts a `flownexus` database created on **2026-09-16 / 2026-09-21** by an **earlier/different codebase** (`V0001__create_flyway_baseline.sql` through `V0016__create_user_invitaions.sql`).
- Meanwhile, the Dockerized PostgreSQL 16 container (`flownexus-postgres` defined in `infra/docker-compose.yml` on port `5432`) is **offline** (Docker daemon is not running).
- Because `apps/api/src/main/resources/application.yml` defaults `spring.datasource.url` to `jdbc:postgresql://localhost:5432/flownexus` and no `FLOW_NEXUS_DB_URL` override is set, `mvn spring-boot:run` connects to the local PostgreSQL 18 `flownexus` database.
- Flyway normalizes zero-padded version numbers (`0001` ≡ `1`, …, `0012` ≡ `12`), so it compares the stored checksums of `V0001`–`V0012` in `public.flyway_schema_history` against the workspace's `V1`–`V12` files, failing validation on all 12 versions.

**Critical Safety Finding:** Because `public` in `localhost:5432/flownexus` belongs to an incompatible schema (`33` tables from `V0001`–`V0016` with existing rows in `tenants`, `users`, `roles`, `permissions`, and `workflow_definitions`), running `flyway repair`, `flyway clean`, or dropping `public` would **not** fix the schema mismatch and risks destroying data from that earlier database.

---

## 2. Exact Startup Failure

When running `mvn spring-boot:run` in `apps/api`:
- Spring Boot initializes `Flyway` before `EntityManagerFactory` (`ddl-auto: validate`).
- `Flyway.validate()` fails with `org.flywaydb.core.api.exception.FlywayValidateException`:
  - `Migration checksum mismatch for migration version 0001`
    - Applied to database: `-2061529748`
    - Resolved locally: `260167541`
  - Similar checksum mismatches occur for versions `0002` through `0012`.
- Downstream startup chain failure:
  - Flyway initialization fails → JPA `EntityManagerFactory` cannot initialize → `TenantUserRepository` cannot initialize → `AuthService` cannot initialize → Embedded Tomcat / Spring Boot application startup aborts.

---

## 3. Migration Files Inspection

All migration files in `apps/api/src/main/resources/db` were inspected for naming, encoding (`UTF-8` without BOM), and line endings (`LF`, `CRLF = False`):

| Version | Directory | Filename | Size (Bytes) | Line Endings | UTF-8 BOM |
|---|---|---|---|---|---|
| `V1` | `db/migration` | `V1__phase1_tenant_identity_audit.sql` | 3352 | LF | No |
| `V2` | `db/migration` | `V2__phase2_organization_invitations_membership.sql` | 3070 | LF | No |
| `V3` | `db/migration` | `V3__phase3_workflow_definition.sql` | 8279 | LF | No |
| `V4` | `db/migration` | `V4__phase4_workflow_runtime.sql` | 3712 | LF | No |
| `V5` | `db/migration` | `V5__phase5_queues_branches_joins.sql` | 1141 | LF | No |
| `V6` | `db/migration` | `V6__phase6_sla_notifications_attachments.sql` | 4358 | LF | No |
| `V7` | `db/migration` | `V7__phase7_suspension_support_dashboards.sql` | 1707 | LF | No |
| `V8` | `db/migration` | `V8__phase8_billing_foundation.sql` | 1824 | LF | No |
| `V9` | `db/migration` | `V9__auth_rbac_lifecycle_hardening.sql` | 8978 | LF | No |
| `V10` | `db/migration` | `V10__rbac_constraint_hardening.sql` | 428 | LF | No |
| `V11` | `db/postgresql` | `V11__rbac_pg_nulls_not_distinct.sql` | 272 | LF | No |
| `V12` | `db/migration` | `V12__organization_management_activation.sql` | 1916 | LF | No |

**Findings:**
- No duplicate or missing migration versions exist across `classpath:db/migration,classpath:db/postgresql`.
- All 12 files use consistent `LF` line endings and `UTF-8` without BOM.
- None of `V1`–`V11` were modified in the working tree.

---

## 4. Git History Analysis

- **Current branch:** `main` (tracking `remotes/origin/main`).
- **Commit history (`git log -n 10 --oneline -- apps/api/src/main/resources/db`):**
  - `3a76242 feat(platform): add super admin authentication and dashboard`
  - `b58a7a7 chore: initialize FlowNexus project structure`
- **Working tree diff (`git diff HEAD -- apps/api/src/main/resources/db`):** Empty (0 changes to committed `V1`–`V11` files).
- **Untracked migration file:** `apps/api/src/main/resources/db/migration/V12__organization_management_activation.sql` (added in Phase 5.2).

**Conclusion:** The repository's committed migration files (`V1`–`V11`) were **not** altered.

---

## 5. Active Database Identification

- **Configuration source:** `apps/api/src/main/resources/application.yml` (the only Spring configuration file in `apps/api/src/main/resources/`).
- **Active Spring profile:** Default (no `SPRING_PROFILES_ACTIVE` or `FLOW_NEXUS_*` environment overrides set).
- **Datasource URL:** `${FLOW_NEXUS_DB_URL:jdbc:postgresql://localhost:5432/flownexus}` (username `flownexus`, credentials redacted).
- **Flyway configuration:**
  - `spring.flyway.enabled: true`
  - `spring.flyway.locations: classpath:db/migration,classpath:db/postgresql`
- **JPA configuration:**
  - `spring.jpa.hibernate.ddl-auto: validate`
- **Host Port `5432` Listener:**
  - Windows service `postgresql-x64-18` (PostgreSQL Server 18, PID `9052`) is running and bound to port `5432`.
  - Docker daemon (`//./pipe/docker_engine_linux`) is **not** running, so the `flownexus-postgres` PostgreSQL 16 container defined in `infra/docker-compose.yml` is offline.

---

## 6. Flyway Schema History Analysis

Querying `public.flyway_schema_history` in `localhost:5432/flownexus` returned **16 applied migrations** from September 2026:

| installed_rank | version | description | script | checksum | installed_on | success |
|---:|---|---|---|---|---|---|
| 1 | `0001` | `create flyway baseline` | `V0001__create_flyway_baseline.sql` | `-2061529748` | `2026-09-16 20:07:15.981384` | `t` |
| 2 | `0002` | `create tenants` | `V0002__create_tenants.sql` | `-1830580717` | `2026-09-16 20:07:16.39657` | `t` |
| 3 | `0003` | `create roles and permissions` | `V0003__create_roles_and_permissions.sql` | `-1506218188` | `2026-09-16 20:07:16.440308` | `t` |
| 4 | `0004` | `create users` | `V0004__create_users.sql` | `1991555044` | `2026-09-16 20:07:16.54174` | `t` |
| 5 | `0005` | `create user roles` | `V0005__create_user_roles.sql` | `-352480292` | `2026-09-16 20:07:16.583922` | `t` |
| 6 | `0006` | `create organizations` | `V0006__create_organizations.sql` | `-385616024` | `2026-09-16 20:07:16.610596` | `t` |
| 7 | `0007` | `create workflow definitions` | `V0007__create_workflow_definitions.sql` | `-45035748` | `2026-09-16 20:07:16.728215` | `t` |
| 8 | `0008` | `create workflow engine` | `V0008__create_workflow_engine.sql` | `-231977994` | `2026-09-16 20:07:16.895976` | `t` |
| 9 | `0009` | `add parallel execution` | `V0009__add_parallel_execution.sql` | `72620519` | `2026-09-16 20:07:17.027945` | `t` |
| 10 | `0010` | `create sla tracking` | `V0010__create_sla_tracking.sql` | `-1620996204` | `2026-09-16 20:07:17.075711` | `t` |
| 11 | `0011` | `create notifications` | `V0011__create_notifications.sql` | `-1387491075` | `2026-09-16 20:07:17.151789` | `t` |
| 12 | `0012` | `create audit log` | `V0012__create_audit_log.sql` | `-896652055` | `2026-09-16 20:07:17.247593` | `t` |
| 13 | `0013` | `create domain events outbox` | `V0013__create_domain_events_outbox.sql` | `2100977038` | `2026-09-16 20:07:17.304344` | `t` |
| 14 | `0014` | `add cache permissions` | `V0014__add_cache_permissions.sql` | `942369453` | `2026-09-16 20:07:17.359238` | `t` |
| 15 | `0015` | `add ai workflow permissions` | `V0015__add_ai_workflow_permissions.sql` | `1178106739` | `2026-09-16 20:07:17.387455` | `t` |
| 16 | `0016` | `create user invitaions` | `V0016__create_user_invitaions.sql` | `-1430689744` | `2026-09-21 00:49:24.763128` | `t` |

Notice that version `0001` checksum `-2061529748` in `public.flyway_schema_history` matches the exact "Applied to database: `-2061529748`" reported in the startup failure!

---

## 7. Current Schema vs Expected Schema Comparison

The `public` schema in `localhost:5432/flownexus` (`33` tables) has **fundamentally diverged** from the schema expected by `V1`–`V12` (`36` application tables + `flyway_schema_history`):

| Domain Area | `localhost:5432/flownexus` (`public`) | Expected by `V1`–`V12` & JPA Entities |
|---|---|---|
| **Tenant Root** | `tenants` table (`slug`, `status` in `ACTIVE/SUSPENDED/DELETED`); `organizations.tenant_id` FK → `tenants(id)` | No `tenants` table; `organizations` is the tenant root (`org_code`, `legal_name`, `industry`, `country`, `timezone`, `contact_email`, `activated_at`, `status` in `PENDING_ACTIVATION/ACTIVE/SUSPENDED`) |
| **Platform Auth** | Absent (`platform_accounts`, `platform_role_assignments` do not exist) | `platform_accounts`, `platform_role_assignments`, `support_access_sessions` |
| **Identity** | `users` (`first_name`, `last_name`, `version`), `user_roles`, `user_invitations` | `tenant_users` (`user_code`, `display_name`, `token_version`), `tenant_user_roles`, `invitations`, `refresh_tokens`, `password_reset_tokens`, `revoked_tokens` |
| **Audit & Outbox** | `audit_log`, `domain_event_outbox`, `idempotency_keys`, `schema_info` | `audit_events`, `outbox_events` |
| **Workflow Engine** | `workflow_steps`, `workflow_transitions`, `workflow_execution_tasks`, `task_assignments`, `task_sla_trackers`, `parallel_branch_tokens` | `workflow_phases`, `workflow_form_fields`, `workflow_conditions`, `workflow_tasks`, `workflow_parallel_branches`, `sla_trackers`, `task_reassignment_history` |
| **Org Activation & Billing** | Absent | `organization_activation_tokens`, `organization_settings`, `organization_subscriptions`, `billing_invoices` |

---

## 8. Root Cause

**Classification:** Combination of **Wrong Database Connection (Condition 3)** and **Database Belongs to Another Project Version (Condition 2)**, with **Schema Divergence (Condition 5)**.

Specifically:
1. The local Windows PostgreSQL 18 service (`postgresql-x64-18`) is running on `localhost:5432` and holds a `flownexus` database from an earlier/separate project version (`V0001`–`V0016` applied on 2026-09-16/21).
2. The intended FlowNexus PostgreSQL 16 Docker container (`flownexus-postgres` in `infra/docker-compose.yml`) is not running (Docker Desktop is offline).
3. `mvn spring-boot:run` defaults to `jdbc:postgresql://localhost:5432/flownexus` and connects to the local PostgreSQL 18 `flownexus` database.
4. Flyway matches `0001`–`0012` in `public.flyway_schema_history` to `V1`–`V12` in `db/migration` + `db/postgresql`, triggering `FlywayValidateException` checksum mismatches for all 12 versions.

---

## 9. Data Integrity and Data Loss Risk

Exact row counts in `localhost:5432/flownexus` (`public` schema):
- `tenants`: **3 rows**
- `users`: **3 rows**
- `roles`: **3 rows**
- `permissions`: **22 rows**
- `workflow_definitions`: **1 row**
- `flyway_schema_history`: **16 rows**
- `organizations`, `workflow_instances`, `audit_log`, `user_invitations`: **0 rows**

**Risk Assessment:**
- `public` contains existing data from the 2026-09-16/21 database (`tenants`, `users`, `roles`, `permissions`, `workflow_definitions`).
- It must **NOT** be dropped, cleaned, or overwritten.
- Even if Flyway validation were bypassed, Hibernate (`ddl-auto: validate`) would immediately fail because tables like `tenant_users`, `platform_accounts`, `audit_events`, and `organization_activation_tokens` do not exist in `public`.

---

## 10. Recovery Options Evaluated

### Option A: Restore original migration files
- **Evaluation:** **Not applicable.** Git history confirms `V1`–`V11` were never modified; the checksums in `public.flyway_schema_history` come from completely different migration scripts (`V0001__create_flyway_baseline.sql` .. `V0012__create_audit_log.sql`) from another project version.

### Option B: Run `flyway repair`
- **Evaluation:** **Unsafe and ineffective.** `flyway repair` would only overwrite checksums in `public.flyway_schema_history` without migrating the schema. The `public` schema (`tenants`, `users`, etc.) does not match `V1`–`V12`, so JPA `ddl-auto: validate` and runtime queries would still fail, and `flyway_schema_history` for the 2026-09 database would be corrupted.

### Option C: Connect to the intended FlowNexus PostgreSQL 16 Docker database or a separate clean database
- **Evaluation:** **Recommended.**
  - **Sub-option C1 (Docker `flownexus-postgres`):** Start Docker Desktop and `docker compose -f infra/docker-compose.yml up -d postgres`, and stop or move the conflicting local `postgresql-x64-18` listener off port `5432` (or map Docker to a distinct port such as `5433` via `FLOW_NEXUS_DB_URL`). This restores the exact PostgreSQL 16 environment used in Phases 1–4 without touching `postgresql-x64-18` data.
  - **Sub-option C2 (Separate DB/Schema on local PostgreSQL):** Create a dedicated database (e.g. `flownexus_v2`) or dedicated schema (`?currentSchema=flownexus_app`) on local PostgreSQL and point `FLOW_NEXUS_DB_URL` to it, leaving `public` in `flownexus` completely untouched.
- **Risks & Conditions:** Must ensure `localhost:5432` port conflict between `postgresql-x64-18` and Docker `flownexus-postgres` is resolved so the app does not silently connect to the wrong PostgreSQL instance.

### Option D: Create new forward-only migrations
- **Evaluation:** **Not applicable.** You cannot write forward-only migrations from `V0016` (an unrelated 33-table schema) to `V1`–`V12` without breaking all clean-DB migrations (`V1`–`V12` used by H2 tests and Docker PostgreSQL 16).

---

## 11. Recommended Recovery Procedure (Not Executed)

1. **Preserve existing data:** Leave `postgresql-x64-18` database `flownexus` (`public` schema) completely untouched.
2. **Use the intended FlowNexus PostgreSQL 16 Docker instance (or a dedicated DB/schema):**
   - Start Docker Desktop and run `docker compose -f infra/docker-compose.yml up -d postgres`.
   - Ensure `FLOW_NEXUS_DB_URL` points exclusively to the `flownexus-postgres` container (either stop `postgresql-x64-18` so Docker owns `5432`, or expose Docker on another port like `5433` and set `FLOW_NEXUS_DB_URL=jdbc:postgresql://localhost:5433/flownexus`).
3. **Start the application:** Run `mvn -f apps/api/pom.xml spring-boot:run` and allow Flyway to validate `V1`–`V11` and apply `V12` (or `V1`–`V12` on a fresh DB).

---

## 12. Verification Commands (Post-Recovery)

After explicit approval and executing the chosen recovery option:
1. Verify port `5432` (or configured port) points to the intended PostgreSQL instance:
   - `docker ps` (confirm `flownexus-postgres` is healthy)
2. Verify Flyway migration state:
   - `SELECT version, description, script, success FROM flyway_schema_history ORDER BY installed_rank;`
3. Start Spring Boot and verify `/actuator/health`:
   - `mvn -f apps/api/pom.xml spring-boot:run`
   - `curl http://localhost:8080/actuator/health`

---

## 13. Remaining Unknowns

- Because Docker Desktop was not running during this read-only investigation, we could not inspect the contents/volume (`pgdata`) of the `flownexus-postgres` Docker container to confirm whether it currently holds Phase 1–4 development data at `V11` (ready for `V12`).
