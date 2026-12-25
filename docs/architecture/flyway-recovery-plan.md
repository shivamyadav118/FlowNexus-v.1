# FlowNexus — Flyway Recovery Plan (Safe Database Routing)

**Date:** 2026-11-30  
**Workspace:** `E:\Nexora v.1`  
**Status:** Proposal Only — Awaiting Explicit Approval (no files, containers, volumes, or databases were modified)

---

## 1. Findings

### 1.1 Docker Compose & Volume Inspection (`infra/docker-compose.yml`)

| Setting | Value |
|---|---|
| **Service Name** | `postgres` (`image: postgres:16-alpine`) |
| **Container Name** | `flownexus-postgres` (currently `Up`, `healthy`) |
| **Host Port Mapping** | `"5432:5432"` (`0.0.0.0:5432 -> 5432/tcp`) |
| **Database Name** | `flownexus` (`POSTGRES_DB: flownexus`) |
| **Username** | `flownexus` (`POSTGRES_USER: flownexus`) |
| **Persistent Volume** | Named volume `pgdata` mounted at `/var/lib/postgresql/data` |
| **Actual Docker Volume Name** | `infra_pgdata` (already exists and is mounted to `flownexus-postgres`) |

### 1.2 Existing Docker Volume Contents (`flownexus-postgres`)

Inspecting `flownexus-postgres` directly via `docker exec` confirmed it is **NOT** a fresh/empty database — it already contains the authentic FlowNexus PostgreSQL 16 schema and data:
- **PostgreSQL Version:** `PostgreSQL 16.14 on x86_64-pc-linux-musl`
- **Flyway Schema History (`11` migrations applied, `success = t`):**
  - `V1__phase1_tenant_identity_audit.sql` (checksum `260167541` — matches the `"Resolved locally: 260167541"` from the startup error)
  - `V2` through `V10` (`db/migration`)
  - `V11__rbac_pg_nulls_not_distinct.sql` (`db/postgresql`, checksum `175416951`)
  - Ready for `V12__organization_management_activation.sql`.
- **Existing Data:**
  - `platform_accounts`: `1` row
  - `audit_events`: `2` rows
  - `organizations`, `tenant_users`, `workflow_definitions`, `workflow_instances`: `0` rows

### 1.3 Why `mvn spring-boot:run` Still Hit Windows PostgreSQL 18

- Windows service `postgresql-x64-18` is listening on `[::]:5432` (IPv6), while Docker `flownexus-postgres` binds `0.0.0.0:5432` (IPv4).
- In `apps/api/src/main/resources/application.yml`, `spring.datasource.url` defaults to:
  ```yaml
  url: ${FLOW_NEXUS_DB_URL:jdbc:postgresql://localhost:5432/flownexus}
  ```
- On Windows, `localhost` resolves to IPv6 `::1` first, routing JDBC connections to **Windows PostgreSQL 18** (`V0001`–`V0016`) instead of **Docker PostgreSQL 16** (`V1`–`V11`).

---

## 2. Safest Datasource Routing Strategy

To guarantee `mvn spring-boot:run` **always** connects to Docker PostgreSQL 16 (`flownexus-postgres`) without altering or stopping Windows PostgreSQL 18:

1. **Eliminate the port `5432` collision on `localhost`:**
   - Change the host port mapping in `infra/docker-compose.yml` from `"5432:5432"` to `"127.0.0.1:5433:5432"`.
   - Recreating the `postgres` container with `docker compose -f infra/docker-compose.yml up -d postgres` updates only the port binding while **preserving `infra_pgdata` untouched**.
2. **Explicitly target `127.0.0.1:5433` in Spring Boot:**
   - **Minimum permanent change (recommended):** Update the default `spring.datasource.url` in `apps/api/src/main/resources/application.yml` from `jdbc:postgresql://localhost:5432/flownexus` to `jdbc:postgresql://127.0.0.1:5433/flownexus` (keeping `${FLOW_NEXUS_DB_URL:...}` env override support intact).
   - **Zero-code alternative:** Leave `application.yml` unchanged and always export `FLOW_NEXUS_DB_URL=jdbc:postgresql://127.0.0.1:5433/flownexus` in the shell before running `mvn spring-boot:run`. (Higher risk of accidentally omitting the env var and hitting port `5432` again.)

---

## 3. Recommended Recovery Steps (Pending Approval)

1. **Update `infra/docker-compose.yml`:**
   - Change `ports:` for `postgres` from `"5432:5432"` to `"127.0.0.1:5433:5432"`.
2. **Recreate only the `postgres` container (preserving `infra_pgdata`):**
   - Run `docker compose -f infra/docker-compose.yml up -d postgres`.
   - Confirm `infra_pgdata` is still attached and `V1`–`V11` + existing rows remain intact.
3. **Update `apps/api/src/main/resources/application.yml`:**
   - Change `spring.datasource.url` default to `jdbc:postgresql://127.0.0.1:5433/flownexus`.
4. **Run Pre-Flight Verification (Section 5) BEFORE starting Spring Boot.**
5. **Start the application:**
   - Run `mvn -f apps/api/pom.xml spring-boot:run`.
   - Flyway will validate `V1`–`V11` and apply `V12__organization_management_activation.sql` to `flownexus-postgres`.

---

## 4. Expected Risks & Mitigations

| Risk | Mitigation |
|---|---|
| **Accidental volume deletion during compose recreate** | Never run `docker compose down -v` or `docker volume rm`. Only run `docker compose -f infra/docker-compose.yml up -d postgres`. |
| **Connecting to Windows PostgreSQL 18 via `localhost` IPv6** | Bind Docker to `127.0.0.1:5433:5432` and use `127.0.0.1:5433` in `application.yml` — Windows PostgreSQL 18 is not listening on `5433`. |
| **Other scripts/tools expecting `localhost:5432`** | Check `PostgresV12MigrationVerificationTest` or local env docs; `PostgresConcurrentTaskClaimTest` / `PostgresV12MigrationVerificationTest` are env-gated and can target `5433` if needed. |
| **Windows PostgreSQL 18 impact** | None — the Windows `postgresql-x64-18` service is never stopped, altered, or connected to. |

---

## 5. Pre-Flight & Post-Recovery Verification Commands

### Step A — Pre-Flight Verification (Before Allowing Flyway to Migrate)

Verify that `127.0.0.1:5433` reaches **PostgreSQL 16.14** and shows **`V1`–`V11`** (not PostgreSQL 18 and not `0001`–`0016`):

```powershell
# 1. Confirm container port binding and volume mount
docker ps --filter "name=flownexus-postgres"
docker inspect flownexus-postgres --format "{{json .Mounts}}"

# 2. Verify PostgreSQL version and Flyway history over TCP 127.0.0.1:5433
$env:PGPASSWORD="flownexus"
psql -h 127.0.0.1 -p 5433 -U flownexus -d flownexus -c "SELECT version();"
psql -h 127.0.0.1 -p 5433 -U flownexus -d flownexus -c "SELECT installed_rank, version, description, success FROM flyway_schema_history ORDER BY installed_rank;"
```

Only proceed to `mvn spring-boot:run` if `version()` reports `PostgreSQL 16.x` and `flyway_schema_history` shows versions `1` through `11`.

### Step B — Start Application & Verify `V12` Applied

```powershell
mvn -f apps/api/pom.xml spring-boot:run
```

Confirm `V12` is recorded in `flownexus-postgres`:

```powershell
$env:PGPASSWORD="flownexus"
psql -h 127.0.0.1 -p 5433 -U flownexus -d flownexus -c "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;"
```

Confirm Windows PostgreSQL 18 on `localhost:5432` remains completely untouched:

```powershell
$env:PGPASSWORD="flownexus"
psql -h localhost -p 5432 -U flownexus -d flownexus -c "SELECT count(*) FROM public.flyway_schema_history;"
```
