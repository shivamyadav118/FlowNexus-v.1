# FlowNexus — Phase 5 Workflow Runtime Regression Test Audit for LLD-04

**Target Test Class:** `apps/api/src/test/java/com/flownexus/integration/Phase5QueuesConditionsParallelTest.java`  
**Baseline:** `docs/architecture/LLD-04-WORKFLOW-DESIGNER-PUBLISHER.md`  
**Mode:** Read-only audit & documentation (no production or test code modified)  
**Date:** 2026-12-26

---

## 1. Executive Summary

`Phase5QueuesConditionsParallelTest.java` (545 lines, 5 `@Test` methods) provides a strong authorization-hardened regression baseline for **role-based task queues, atomic/concurrent task claiming, department-scoped reassignment, conditional routing, ALL-join parallel approvals, and parallel rejection with sibling cancellation**.

However, as the regression baseline for **LLD-04 Workflow Designer & Publisher**, `Phase5QueuesConditionsParallelTest` (and the broader integration suite) still has targeted gaps around:
- **Concurrent `ANY_ONE` approvals** and **duplicate/post-completion approval or rejection** races (`409` / `400` idempotency).
- **Sibling SLA tracker state** and **`AUTO_CANCELLED_ANY_ONE` / `CANCELLED` workflow history** verification after parallel cancellation.
- **Cross-tenant instance/task read isolation and cross-tenant approve/reject** within the Phase 5 runtime suite (partially covered in `Phase4VisibilityAndAuthorizationTest`).
- **Conditional routing edge cases** (`ConditionEvaluator` with missing/null fields returning `false`, and invalid condition expressions rejected by `WorkflowGraphValidator` / `ConditionEvaluator`).
- **Reassignment scope enforcement** (e.g., Dept Manager attempting to reassign an org-wide task with `targetDepartmentId == null`, or reassigning a non-open task) and **audit event persistence** (`AuditEvent` rows for claim/reassign/approve/reject).

LLD-04 definition-level behaviors (published-version immutability, deep-copy & UUID remapping under `WF-DEC-03`, unauthorized definition mutations under `WF-DEC-01`, and `ANY_ONE` sequential approval/rejection under `WF-DEC-02`) are already covered in `Phase2AWorkflowDesignerBackendTest.java`, `Phase3WorkflowDefinitionTest.java`, and `Phase4WorkflowRuntimeTest.java` — they should **not** be duplicated unnecessarily in Phase 5, but gaps not covered anywhere should be added.

---

## 2. Existing Coverage Matrix (`Phase5QueuesConditionsParallelTest.java`)

| Capability | Covered? | Test Method & Lines | What Is Actually Asserted |
| :--- | :---: | :--- | :--- |
| **Role-based task queues** | Yes | `queueAtomicClaimAndManagerReassignment` (L156–170) | Ordinary employee (`emp1Token`) sees `[]` on `GET /api/queues/tasks?roleCode=FINANCE_APPROVER`; authorized `fin1Token` sees 1 queued task. |
| **Atomic task claiming** | Yes | `queueAtomicClaimAndManagerReassignment` (L193–204) | `fin1Token` claims -> `200`, `status == CLAIMED`, `assigneeId == fin1Id`; subsequent `fin2Token` claim -> `409 Conflict`. |
| **Concurrent claims** | Yes | `concurrentClaimsAllowExactlyOneSuccessfulClaimant` (L233–278) | Two threads (`fin1Token`, `fin2Token`) synchronized via `CountDownLatch` hit `POST /api/queues/tasks/{taskId}/claim`; asserts status set is `{200, 409}` and `ExecutorService` shuts down in `finally`. |
| **Manager reassignment** | Yes | `queueAtomicClaimAndManagerReassignment` (L206–230) | `emp1Token` -> `403`, `otherDeptMgrToken` -> `403`, `mgrToken` -> `200`, `assigneeId == fin2Id`, `originalClaimantId == fin1Id`; `fin2Token` then approves to `COMPLETED`. |
| **Conditional branching** | Yes | `conditionalBranchRoutesBasedOnFormData` (L281–346) | `amount > 1000` (`2500`) routes to `VP` (`emp1` & `lead` get `403`; `vp` approves -> `COMPLETED`, `tasks.size() == 1`); `amount <= 1000` (`500`) routes to `LEAD` (`vp` gets `403`; `lead` approves -> `COMPLETED`, `tasks.size() == 1`). |
| **ALL parallel join** | Yes | `parallelSplitWaitsForAllBranchesBeforeJoinAndCompletes` (L349–400) | Split creates 2 `branch-*` tasks (`LEGAL`, `SECURITY`); cross-role/employee approvals get `403`; `legalToken` approval keeps instance `IN_PROGRESS`; `securityToken` approval moves instance to `COMPLETED`. |
| **Parallel rejection** | Yes | `parallelBranchRejectionImmediatelyTerminatesInstanceAndCancelsSibling` (L403–458) | `emp1Token` reject -> `403`; `legalToken` reject -> `200`, `status == REJECTED`. |
| **Sibling task cancellation** | Yes | `parallelBranchRejectionImmediatelyTerminatesInstanceAndCancelsSibling` (L442–457) | Explicitly iterates `GET /api/instances/{instId}/tasks` and asserts `legalTaskId` is `REJECTED` and `securityTaskId` is `CANCELLED`. |
| **Cross-department authorization** | Partial | `queueAtomicClaimAndManagerReassignment` (L179–182, 211–215) | `otherDeptFinToken` claim -> `403`; `otherDeptMgrToken` reassign -> `403`. Does not test cross-dept `listQueuedTasks?departmentId=...` (covered in `Phase4VisibilityAndAuthorizationTest`). |
| **Cross-tenant isolation** | Partial | `queueAtomicClaimAndManagerReassignment` (L184–191) | `otherTenantAdminToken` claim & reassign -> `404`. Does not test cross-tenant `GET /api/instances/{id}`, `GET /tasks`, `approve`, or `reject` in Phase 5. |

---

## 3. Missing Regression Tests Assessment (16 Areas)

| # | Area | Status in `Phase5` | Status in Peer Tests | Gap Assessment & Priority |
| :-: | :--- | :--- | :--- | :--- |
| 1 | **`ANY_ONE` parallel approval** | Missing | **Covered** in `Phase2AWorkflowDesignerBackendTest.wfDec02_anyOneParallelApprovalCancelsSiblingAndRejectionEndsImmediately` (L312) | **P2** — Already covered for sequential single-approval `ANY_ONE` and rejection in Phase 2A. |
| 2 | **Concurrent `ANY_ONE` approvals** | Missing | Missing everywhere | **P0** — High risk: two eligible approvers on separate branches calling `POST .../approve` simultaneously on an `ANY_ONE` split must serialize via `instanceRepo.findByIdAndTenantIdForUpdate`, yielding 1 completion and 1 conflict/rejection (not double-advancing or deadlocking). |
| 3 | **Duplicate approval / rejection requests** | Missing | Missing everywhere | **P0** — Calling `approve` twice or `reject` after `approve`/`COMPLETED`/`REJECTED` must return `409`/`400` without mutating state or duplicating history/audit rows. |
| 4 | **Atomic sibling cancellation** | Partial (ALL-reject only) | Covered for `ANY_ONE` in `Phase2AWorkflowDesignerBackendTest` (sequential) | **P1** — Verify `WorkflowParallelBranch` status (`CANCELLED`) in addition to `WorkflowTask` status on both `REJECTED` and `ANY_ONE` cancellation. |
| 5 | **Sibling SLA tracker state** | Missing | `Phase6SlaNotificationsAttachmentsTest` covers SLA basics, not `ANY_ONE` sibling SLA completion | **P1** — Assert `SlaTracker` for the cancelled sibling task is completed/closed (not left `OPEN` to fire spurious breach alerts) after `ANY_ONE` approval or parallel rejection. |
| 6 | **Workflow history for cancellation** | Missing | Missing for `AUTO_CANCELLED_ANY_ONE` | **P1** — `WorkflowRuntimeService.approveTask` writes `AUTO_CANCELLED_ANY_ONE` history; `rejectTask` cancels siblings without a separate `CANCELLED` history row on sibling tasks. Assert exact expected history records in `GET /api/instances/{id}/history`. |
| 7 | **Cross-tenant instance and task read isolation** | Missing | **Covered** in `Phase4VisibilityAndAuthorizationTest` (`orgAdminSeesAllOwnOrganizationInstancesButCrossTenantAccessIsDenied`) | **P2** — Covered in Phase 4; optional sanity check in Phase 5. |
| 8 | **Cross-tenant approval and rejection** | Missing | Missing in Phase 5 | **P1** — Verify `otherTenantAdminToken` calling `POST /api/instances/{instId}/tasks/{taskId}/approve` and `/reject` returns `404` (non-disclosing) and leaves instance/tasks unchanged. |
| 9 | **Published workflow version pinning** | Missing | **Covered** in `Phase4WorkflowRuntimeTest.draftEditSubmitPinsVersionAndLocksDraftEdits` (L136) | **P2** — Covered in Phase 4. |
| 10 | **Deep-copy and UUID reference remapping** | Missing | **Covered** in `Phase2AWorkflowDesignerBackendTest.crudReorderValidationDeepCopyAndCrossTenantIsolation` (L172) | **P2** — Covered in Phase 2A (`WF-DEC-03`). |
| 11 | **Published-version immutability** | Missing | **Covered** in `Phase3WorkflowDefinitionTest.publishSucceedsAndVersionIsImmutable` (L196) | **P2** — Covered in Phase 3. |
| 12 | **Unauthorized definition mutations** | Missing | **Covered** in `Phase2AWorkflowDesignerBackendTest.wfDec01OptionA_independentPermissionsAndDefaultEmployeeDenial` (L104) | **P2** — Covered in Phase 2A (`WF-DEC-01`). |
| 13 | **Conditional routing with missing/null fields** | Missing | Missing everywhere | **P1** — `ConditionEvaluator.evaluate` returns `false` when `fieldNode == null || fieldNode.isNull()`. Verify an instance submitted with `{}` or `{"amount": null}` routes deterministically to `falsePhaseId` (`LEAD`). |
| 14 | **Invalid condition expressions** | Missing | Partial in `WorkflowGraphValidator` unit/Phase2A checks | **P1** — Verify `POST .../validate` and `POST .../publish` reject malformed expressions (e.g., `"amount >> 1000"` or `"unknownOp"`), and runtime `ConditionEvaluator` rejects unsupported syntax safely. |
| 15 | **Reassignment scope enforcement** | Partial | `Phase5` tests cross-dept manager (`otherDeptMgrToken`) -> `403` | **P1** — Missing tests for: (a) Dept Manager attempting to reassign a task with `targetDepartmentId == null` (`403`), (b) reassigning a `COMPLETED`/`CANCELLED` task (`409`), and (c) `TaskReassignmentHistory` persistence (partially in `Phase10AuthRbacLifecycleTest`). |
| 16 | **Audit event generation** | Missing | Covered for Phase B/C in designation/invitation tests | **P1** — Assert `AuditEvent` records (`CLAIM`, `REASSIGN`, `APPROVE`, `REJECT`) are persisted with accurate `tenantId`, `actorId`, and `entityId`. |

---

## 4. Test Reliability & Isolation Inspection

1. **Test isolation & random identifiers (`Phase5QueuesConditionsParallelTest.setup`):**
   - Generates fresh `UUID.randomUUID()` for `tenantId`, `orgId`, `deptId`, `otherDeptId`, `otherTenantId`, and a 6-char random suffix `uniq` for emails/names per `@Test` method. Good isolation across tests.
2. **Thread safety & `MockMvc` in `concurrentClaimsAllowExactlyOneSuccessfulClaimant` (L233–278):**
   - Uses `ExecutorService pool = Executors.newFixedThreadPool(2)` with `CountDownLatch` (`ready` and `go`) and shuts down via `pool.shutdownNow()` in `finally`.
   - **Minor reliability note:** Running concurrent `MockMvc` calls on H2 in-memory DB tests the Spring MVC + JPA path, whereas real PostgreSQL row-level locking (`SELECT ... FOR UPDATE`) is only exercised under the `postgres` profile (`PostgresConcurrentTaskClaimTest` / `PostgresPhaseBConcurrencyAndConstraintsTest`). Additionally, `pool.awaitTermination(...)` is not called after `pool.shutdownNow()`, though `f1.get(10, TimeUnit.SECONDS)` and `f2.get(10, TimeUnit.SECONDS)` already block until both tasks finish.
3. **Database cleanup / rollback:**
   - The class is **not** `@Transactional` (intentionally, because `MockMvc` + multi-threaded claims require committed data visible across threads/requests). Each test creates isolated random `tenantId`s, preventing cross-test pollution, though data accumulates in the H2 schema during the test class run.
4. **Flaky assertion risk:**
   - Low. Assertions check exact IDs, statuses, and `Set.of(200, 409)` rather than thread execution order or sleep timers.

---

## 5. Recommended Additional Test Cases (Prioritized)

| Priority | Proposed Test Case | Target Location | LLD-04 Dependency |
| :---: | :--- | :--- | :--- |
| **P0** | `concurrentAnyOneApprovalsAllowOneWinnerAndRejectSecond` — 2 threads (`legalToken`, `securityToken`) approve an `ANY_ONE` split simultaneously; assert `{200, 409}`, instance `COMPLETED`, sibling branch/task `CANCELLED`, sibling `SlaTracker` closed. | `Phase5QueuesConditionsParallelTest` (or `PostgresPhase5ConcurrencyTest`) | `WF-DEC-02`, `WorkflowInstanceRepository.findByIdAndTenantIdForUpdate` |
| **P0** | `duplicateApprovalAndRejectionAreRejected` — second `approve` on completed task and `reject` on completed instance return `409`/`400` with no duplicate history. | `Phase5QueuesConditionsParallelTest` | `WorkflowRuntimeService.approveTask` / `rejectTask` |
| **P1** | `anyOneCancellationClosesSiblingSlaAndRecordsHistory` — verify `SlaTracker` and `AUTO_CANCELLED_ANY_ONE` history entry after `ANY_ONE` approval. | `Phase5QueuesConditionsParallelTest` | `WF-DEC-02`, `SlaService.completeTaskSla` |
| **P1** | `crossTenantApproveAndRejectReturnNotFound` — `otherTenantAdminToken` calling `approve`/`reject` gets `404`. | `Phase5QueuesConditionsParallelTest` | Tenant isolation |
| **P1** | `conditionalRoutingWithMissingOrNullFieldRoutesToFalseBranch` & `invalidConditionExpressionRejectedOnValidateAndPublish`. | `Phase5QueuesConditionsParallelTest` | `ConditionEvaluator`, `WorkflowGraphValidator` |
| **P1** | `deptManagerCannotReassignOrgWideOrClosedTask` — `targetDepartmentId == null` -> `403`; `COMPLETED` task -> `409`. | `Phase5QueuesConditionsParallelTest` | `WorkflowRuntimeService.reassignTask` |
| **P1** | `runtimeActionsPersistAuditEvents` — verify `AuditEventRepository` records for `CLAIM`, `REASSIGN`, `APPROVE`, `REJECT`. | `Phase5QueuesConditionsParallelTest` | `AuditService.recordTenantEvent` |

---

## 6. Architectural Note / Ambiguity for Product Owner

- In `WorkflowRuntimeService.rejectTask`, sibling open tasks are set to `TaskStatus.CANCELLED`, whereas `WorkflowRuntimeService.approveTask` (for `ANY_ONE`) additionally writes a `WorkflowInstanceHistory` entry (`AUTO_CANCELLED_ANY_ONE`) and calls `slaService.completeTaskSla(tenantId, openTask.getId())`. In `rejectTask`, `slaService.completeInstanceSlas(tenantId, instanceId)` closes SLAs, but no per-sibling `WorkflowInstanceHistory` cancellation row is written. Confirm whether sibling cancellation history on `rejectTask` should remain instance-level (`REJECTED`) or also emit per-task cancellation history.

---

**Status:** Audit complete. Awaiting Product Owner review before adding the recommended regression tests or starting Phase 2B frontend work.
