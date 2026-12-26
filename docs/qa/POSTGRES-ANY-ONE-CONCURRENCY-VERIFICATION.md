# FlowNexus — PostgreSQL `ANY_ONE` Concurrency Test Verification Report

**Target Test:** `apps/api/src/test/java/com/flownexus/integration/PostgresPhase5AnyOneConcurrencyTest.java`  
**Baseline:** `WF-DEC-02` (`LLD-04-WORKFLOW-DESIGNER-PUBLISHER.md`)  
**Date:** 2026-12-26

---

## 1. Execution Command & Test Results

- **Command:**
  ```powershell
  cd "e:\Nexora v.1\apps\api"; mvn test "-Dtest=PostgresPhase5AnyOneConcurrencyTest,PostgresV19WorkflowMigrationTest"
  ```
- **Results:**
  - `PostgresPhase5AnyOneConcurrencyTest`: **`Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`** (`34.75 s`)
  - `PostgresV19WorkflowMigrationTest`: **`Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`** (`4.979 s`)
  - **Combined:** **`Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`** (`BUILD SUCCESS`)

---

## 2. Datasource, PostgreSQL Version & Flyway Evidence

- **Spring Profile:** `@ActiveProfiles("postgres")` uses `apps/api/src/main/resources/application.yml` (`url: ${FLOW_NEXUS_DB_URL:jdbc:postgresql://localhost:5432/flownexus}`, `spring.flyway.locations: classpath:db/migration,classpath:db/postgresql`).
- **Observed JDBC Metadata (from `DataSource.getConnection().getMetaData()` during test execution):**
  ```text
  PostgresPhase5AnyOneConcurrencyTest JDBC: product=PostgreSQL version=16.14 url=jdbc:postgresql://localhost:5432/flownexus
  ```
  - Verified `getDatabaseProductName() == "PostgreSQL"` and `getDatabaseMajorVersion() == 16`.
- **Flyway Verification:**
  - Log: `Successfully validated 19 migrations` / `Current version of schema "public": 19`.
  - Test query against `flyway_schema_history WHERE success = true` confirmed versions `"18"` and `"19"` are applied.

---

## 3. Transaction & Locking Analysis

1. **Transaction Boundary (`WorkflowRuntimeService.java`):**
   - `WorkflowRuntimeService` is annotated with `@Transactional` at the class level (`WorkflowRuntimeService.java:34`).
   - Both `approveTask` (`WorkflowRuntimeService.java:305`) and `rejectTask` (`WorkflowRuntimeService.java:411`) execute `instanceRepo.findByIdAndTenantIdForUpdate(instanceId, tenantId)` (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) as their first database read inside the active Spring transaction.
2. **Lock Contention Between Concurrent Threads:**
   - Both concurrent HTTP requests (`POST .../approve` vs `POST .../approve`, and `POST .../approve` vs `POST .../reject`) run in separate `ExecutorService` threads, each opening its own Spring MVC dispatch and PostgreSQL transaction from `HikariPool-1`.
   - The first transaction acquires the `FOR UPDATE` row lock on `workflow_instances` for `instId`, transitions the instance (`COMPLETED` or `REJECTED`), cancels the sibling task and branch, closes SLAs, writes history, and commits.
   - The second transaction blocks on `findByIdAndTenantIdForUpdate` until the first commits, then observes the terminal state (`instance.getStatus() != InstanceStatus.IN_PROGRESS` or `instance.reject(...)` / `task.reject(...)`) and throws `IllegalStateException` -> HTTP `409 Conflict`.
3. **Assertion & Cleanup Hardening Applied:**
   - Replaced `Set.of(s1, s2)` with `assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 409)` so duplicate statuses (`[200, 200]` or `[409, 409]`) fail with an explicit AssertJ mismatch instead of `IllegalArgumentException`.
   - Verified `APPROVED` history `taskId` equals `completedTask.getId()` and `AUTO_CANCELLED_ANY_ONE` history `taskId` equals `cancelledTask.getId()`.
   - Verified both `SlaTracker`s have `SlaStatus.COMPLETED`, `completedAt != null`, and `breachedAt == null`.
   - Replaced immediate `shutdownNow()` with `pool.shutdown()`, bounded `awaitTermination(5, TimeUnit.SECONDS)`, and `shutdownNow()` fallback; `Future.get(15, TimeUnit.SECONDS)` propagates any execution failure.

---

## 4. Concurrent `ANY_ONE` Approval vs. Rejection Coverage

Added `postgresConcurrentAnyOneApprovalVsRejectionSerializesCleanly`:
- Races `legalToken` (`POST .../approve`) against `securityToken` (`POST .../reject`) on an `ANY_ONE` split without assuming a predetermined winner.
- Asserts `{200, 409}` and validates both valid terminal outcomes:
  - **If `InstanceStatus.COMPLETED`:** `legalTask` is `COMPLETED`, `securityTask` is `CANCELLED`, 1 `COMPLETED` + 1 `CANCELLED` branch, both SLAs `COMPLETED` (`breachedAt == null`), 1 `APPROVED` (`legalTaskId`), 1 `AUTO_CANCELLED_ANY_ONE` (`securityTaskId`), 0 `REJECTED`.
  - **If `InstanceStatus.REJECTED`:** `securityTask` is `REJECTED`, `legalTask` is `CANCELLED`, both branches `CANCELLED`, both SLAs `COMPLETED` (`breachedAt == null`), 1 `REJECTED` (`securityTaskId`), 0 `APPROVED`, 0 `AUTO_CANCELLED_ANY_ONE`.

---

## 5. Remaining Gaps / Known Production Notes (Unchanged)

- **`DEF-P5-01` (Medium, previously reported):** `WorkflowRuntimeService.enterPhase` (`PARALLEL_SPLIT`) does not automatically call `slaService.startTaskSla(...)` for parallel branch tasks; `PostgresPhase5AnyOneConcurrencyTest` explicitly invokes `slaService.startTaskSla(...)` to exercise SLA closure.
- **`DEF-P5-02` (Low, previously reported):** `WorkflowRuntimeService.rejectTask` runs `verifyTaskActionAuthorization` before checking `InstanceStatus.IN_PROGRESS`.
- **`WF-DEC-04` (Pending PO Approval):** `rejectTask` does not emit a per-task `AUTO_CANCELLED_REJECTION` history row; left unasserted per instructions.

---

**Status:** PostgreSQL 16 `ANY_ONE` concurrency verification passed. Stopped prior to Phase 2B.
