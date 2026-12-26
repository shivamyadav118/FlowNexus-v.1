# FlowNexus — DEF-P5-01 Parallel Branch SLA Auto-Start Remediation Report

**Defect:** `DEF-P5-01` — Parallel branch tasks created by `WorkflowRuntimeService.enterPhase()` (`PARALLEL_SPLIT`) did not automatically start their `SlaTracker`s.  
**Date:** 2026-12-26

---

## 1. Root Cause

In `WorkflowRuntimeService.enterPhase()` (`apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java`):
- `case HUMAN_TASK, APPROVAL ->` saved the `WorkflowTask` and immediately called `slaService.startTaskSla(tenantId, instance.getOrganizationId(), instance.getId(), created.getId(), phase.getId(), Instant.now())`.
- `case PARALLEL_SPLIT ->` saved each branch `WorkflowTask` inside the `for (WorkflowPhase bp : branchPhases)` loop without calling `slaService.startTaskSla(...)`.
- Additionally, `SlaService.startTaskSla(...)` (`SlaService.java`) unconditionally inserted a new `SlaTracker` row without checking `trackerRepo.findByTaskIdAndTenantId(taskId, tenantId)` (and `V6__phase6_sla_notifications_attachments.sql` does not enforce a unique constraint on `(tenant_id, task_id)`).

---

## 2. Files Changed

- **Production:**
  - `apps/api/src/main/java/com/flownexus/modules/workflowruntime/application/WorkflowRuntimeService.java`
  - `apps/api/src/main/java/com/flownexus/modules/sla/application/SlaService.java`
- **Tests:**
  - `apps/api/src/test/java/com/flownexus/integration/Phase5QueuesConditionsParallelTest.java`
  - `apps/api/src/test/java/com/flownexus/integration/PostgresPhase5AnyOneConcurrencyTest.java`
- **Documentation:**
  - `docs/qa/DEF-P5-01-PARALLEL-BRANCH-SLA-REMEDIATION-REPORT.md`

No Flyway migrations (`V1`–`V19`) were modified or added. No `WF-DEC-04` (`AUTO_CANCELLED_REJECTION`) behavior was implemented.

---

## 3. Implementation Details

1. **`WorkflowRuntimeService.enterPhase` (`PARALLEL_SPLIT`):**
   - Captured the saved `WorkflowTask created = taskRepo.save(...)` for each parallel branch phase `bp` and invoked:
     `slaService.startTaskSla(tenantId, instance.getOrganizationId(), instance.getId(), created.getId(), bp.getId(), Instant.now());`
   - Because `WorkflowRuntimeService` (`@Transactional`) and `SlaService` (`@Transactional`, default `REQUIRED` propagation) share the same Spring transaction, SLA creation participates atomically in the `submit` / `approveTask` transaction and rolls back cleanly on any failure.
2. **`SlaService.startTaskSla` (Idempotency):**
   - Added a guard checking `trackerRepo.findByTaskIdAndTenantId(taskId, tenantId)` when `taskId != null`, returning the existing `SlaTracker` instead of inserting a duplicate row during retries or repeated processing.
   - Preserved existing `SlaPolicy` lookup (`getPolicy`) and `dueAt` / `reminderAt` calculations.

---

## 4. Tests Added & Updated

1. **`Phase5QueuesConditionsParallelTest.java`:**
   - Removed all manual `slaService.startTaskSla(...)` calls from parallel tests.
   - Updated `parallelSplitWaitsForAllBranchesBeforeJoinAndCompletes`, `parallelBranchRejectionImmediatelyTerminatesInstanceAndCancelsSibling`, and `concurrentAnyOneApprovalsAllowOneWinnerAndCancelSibling` to assert 2 `ACTIVE` `SlaTracker`s exist automatically immediately after `submit`, and both close to `COMPLETED` after terminal transition.
   - Added `parallelSplitAutoStartsIdempotentSlaTrackersWithCustomPolicyAndRollsBackOnFailure`:
     - Verifies custom `SlaPolicy` (`12h` due, `2h` reminder) is applied to all parallel branch trackers.
     - Verifies repeated `slaService.startTaskSla(...)` for the same `taskId` creates no duplicate tracker.
     - Verifies `TransactionTemplate` rollback after `WorkflowRuntimeService.submit(...)` leaves 0 orphan `SlaTracker`s and 0 `WorkflowTask`s.
2. **`PostgresPhase5AnyOneConcurrencyTest.java`:**
   - Removed manual `slaService.startTaskSla(...)` calls from `setupAnyOneScenario(...)`.
   - Asserts 2 `ACTIVE` `SlaTracker`s are automatically created for `legalTaskId` and `securityTaskId` on `submit`, and both close (`SlaStatus.COMPLETED`, `completedAt != null`, `breachedAt == null`) under concurrent `ANY_ONE` approval-vs-approval and approval-vs-rejection on PostgreSQL 16.

---

## 5. Execution & PostgreSQL 16 Evidence

- **Command:**
  ```powershell
  cd "e:\Nexora v.1\apps\api"; mvn test "-Dtest=Phase5QueuesConditionsParallelTest,PostgresPhase5AnyOneConcurrencyTest,Phase6SlaNotificationsAttachmentsTest,ModuleBoundaryTest"
  ```
- **Results:** **`Tests run: 20, Failures: 0, Errors: 0, Skipped: 0`** (`BUILD SUCCESS`)
  - `ModuleBoundaryTest`: `3/3` passed
  - `Phase5QueuesConditionsParallelTest` (H2): `12/12` passed
  - `Phase6SlaNotificationsAttachmentsTest` (H2): `3/3` passed
  - `PostgresPhase5AnyOneConcurrencyTest` (PostgreSQL `16.14`, `jdbc:postgresql://localhost:5432/flownexus`, Flyway schema `19`): `2/2` passed

---

## 6. Remaining Risks

- **`sla_trackers` DB-level uniqueness:** `V6__phase6_sla_notifications_attachments.sql` has no unique index on `(tenant_id, task_id)`. Application-level idempotency in `SlaService.startTaskSla` prevents duplicates in sequential/locked flows; if future asynchronous workers ever race on `startTaskSla` for the same `taskId`, a forward-only migration adding `UNIQUE (tenant_id, task_id)` (where `task_id IS NOT NULL`) can be considered separately.
- **`DEF-P5-02` & `DEF-P5-03`:** Previously reported low-severity items remain untouched per scope boundaries.

---

## 7. Final Acceptance Recommendation

**ACCEPT `DEF-P5-01` REMEDIATION** — Parallel branch tasks now automatically initialize idempotent, policy-compliant `SlaTracker`s inside the workflow transaction boundary, verified across both H2 and PostgreSQL 16.14.
