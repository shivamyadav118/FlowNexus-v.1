# FlowNexus — End-to-End Integration Design

**Version:** `2.0`  
**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL`  
**Scope:** Cross-module Flows A–E, `CR-12` / `CR-15` / `CR-18` Manufacturing Saga & Invariants, `CR-14` Designation Default  
**Date:** `2026-12-29`

---

## 1. End-to-End Flows Overview

| Flow | Name | Primary Modules | Key Integration Pattern |
|---|---|---|---|
| **Flow A** | Organization Onboarding & Tenant Activation | `platform`, `identity`, `organization`, `notifications`, `audit` | Local ACID Tx + `designation_enabled = false` (`CR-14`) + Outbox Email Dispatch (`P-0B`) |
| **Flow B** | AI Document Ingestion & Configuration Publication | `document-intelligence`, `ai-configurator`, `organization`, `workflowdefinition`, `dashboard-engine` | Async Parsing + Immutable Proposal Versioning + Generic Publication Ports (`CR-04`, `CR-10`) |
| **Flow C** | 10,000 Fans Manufacturing Order Lifecycle | `manufacturing`, `workflowruntime`, `sla`, `organization`, `notifications`, `audit` | **Orchestrated Saga (`ManufacturingOrderSaga`)** with Step-Scoped Local ACID Txs + Outbox (`CR-01`, `CR-12`, `CR-15`, `CR-18`) |
| **Flow D** | Workflow Runtime Execution & SLA Escalation | `workflowruntime`, `sla`, `notifications`, `audit` | Pessimistic Instance Locking (`findByIdAndTenantIdForUpdate`) + Outbox Events (`CR-08`) |
| **Flow E** | Dynamic Dashboard Querying & Export | `dashboard-engine`, `reporting-export`, SPI adapters | Read-Only `DashboardWidgetDataProvider` SPI wired at `app-bootstrap` (`CR-09`, `CR-13`) |

---

## 2. Flow A — Organization Onboarding & Tenant Activation (`CR-14`)

1. Platform Super Admin creates organization (`platform`).
2. Local ACID Tx creates `Organization` (`PENDING_ACTIVATION`), `OrganizationSettings` (**`designation_enabled = false` per `V17` & `LLD-02 v1.5`**), initial `TenantUser`, and `OrganizationActivationToken`, and writes an Outbox event.
3. Outbox worker dispatches activation email outside DB Tx via `EmailProvider` (`SmtpEmailProvider` in `dev`, `BrevoEmailProvider` in `prod`).
4. Org Admin opens activation link, sets password, verifies email -> Local ACID Tx transitions `Organization` and `TenantUser` to `ACTIVE`.

---

## 3. Flow B — AI Document Ingestion & Configuration Publication (`CR-04`, `CR-10`)

1. Org Admin uploads SOP / Org Chart / Approval Matrix (`document-intelligence`) -> stored in Object Storage abstraction, malware-scanned, parsed/chunked asynchronously -> `DocumentParsedEvent`.
2. `ai-configurator` generates an **immutable versioned proposal** (`ProposalVersion vN`, `status = PENDING_REVIEW`).
   - Per `OS-DEC-09`, any reporting-line (`manager_user_id`) candidates are flagged informational-only and **blocked from publication**.
3. Any human edit creates `vN+1` and invalidates prior approvals (`CR-04`).
4. After explicit human approval, publication executes idempotently via generic ports (`OrganizationStructurePublicationPort`, `WorkflowDefinitionPublicationPort`, `DashboardConfigPublicationPort`) without `ai-configurator` ever importing `dashboard-engine` internals (`CR-10`).

---

## 4. Flow C — 10,000 Fans Order Lifecycle (`ManufacturingOrderSaga`: `CR-01`, `CR-12`, `CR-15`, `CR-18`)

### 4.1 Orchestration vs. Choreography Decision (`SAGA-DEC-01`)
**Orchestration** via `ManufacturingOrderSaga` (owned by `manufacturing`) is selected over pure choreography because an 18-step manufacturing lifecycle with conditional procurement, partial production batches, QC rework/scrap loops, and partial dispatches requires centralized state visibility, deterministic compensation, and explicit correlation (`(sagaId, correlationId, workflowInstanceId)`).

### 4.2 Transaction Boundary Rule (`CR-15`)
- **NEVER** execute external workflow operations, network calls, or AI/email I/O inside a local business database transaction.
- Every Saga transition runs in its own short local ACID transaction (`Tx_step`), persists durable Saga state (`mfg_order_sagas`) + Outbox event (`outbox_events`), and commits before any async/external dispatch occurs.

### 4.3 Complete 18-Step Lifecycle

| Step | Module | Local ACID Transaction (`Tx_step`) | Outbox / Async Handoff |
|---|---|---|---|
| **1** | `manufacturing` | Validate SKU/BOM, create `SalesOrder` (10,000 Ceiling Fans, `SUBMITTED`) + `ManufacturingOrderSaga` (`INITIATED`) | Emit `StartCommercialApprovalCmd` via Outbox |
| **2** | `workflowruntime` | Outbox consumer starts `SalesOrderApproval` workflow via `WorkflowStartPort` (idempotent by `correlationId`) | Saga state -> `AWAITING_COMMERCIAL_APPROVAL` |
| **3** | `workflowruntime` | Authorized approver approves commercial workflow | Emit `WorkflowOutcomeEvent(APPROVED)` via Outbox |
| **4** | `manufacturing` | Saga consumes `WorkflowOutcomeEvent` (deduped), checks BOM & `InventoryLedger` | Stock OK -> Step 8; shortage -> Step 5 (`AWAITING_PROCUREMENT`) |
| **5** | `manufacturing` -> `workflowruntime` | Create `PurchaseRequisition` for missing components, emit Outbox command to start Procurement workflow | Saga state -> `AWAITING_PROCUREMENT` |
| **6** | `workflowruntime` | Purchase & Finance approvers complete PR workflow | Emit `WorkflowOutcomeEvent(APPROVED)` |
| **7** | `manufacturing` | Record `GoodsReceipt` (supports partial receipts) into `InventoryLedger` (`AVAILABLE += receivedQty`) | When `receivedQty >= shortageQty` -> `MATERIALS_READY` |
| **8** | `manufacturing` | Atomically reserve BOM raw materials (`StockReservation` with `expiresAt` & `RESERVED += reqQty`) | Saga state -> `MATERIALS_RESERVED` |
| **9** | `manufacturing` | Create `ProductionWorkOrder` (e.g., 10 batches x 1,000 fans) assigned to Dept/Team | Saga state -> `PRODUCTION_SCHEDULED` |
| **10** | `manufacturing` | Start Work Order (`IN_PRODUCTION`), track routing stages | Emit `ProductionStartedEvent` |
| **11** | `manufacturing` | Record `ProductionBatch` yield (`producedQty`, `scrapQty`) | Emit `ProductionBatchCompletedEvent` |
| **12** | `manufacturing` -> `workflowruntime` | Emit Outbox command to trigger QC Inspection workflow | Saga state -> `AWAITING_QC` |
| **13** | `workflowruntime` | QC Inspector submits `PASS` / `REWORK` / `FAIL` | Emit `WorkflowOutcomeEvent` |
| **14** | `manufacturing` | `PASS`: credit `FinishedGoodsLot` (`Lot/Serial` tracked); `REWORK`: create rework batch; `FAIL`: log scrap & shortfall | `QC_PASSED` / `REWORK_IN_PROGRESS` / `FAILED_QC_COMPENSATION` |
| **15** | `manufacturing` | Create `DispatchOrder` for verified finished goods lots | Saga state -> `DISPATCH_READY` |
| **16** | `workflowruntime` | Optional Dispatch sign-off workflow (if tenant configured) | Emit `WorkflowOutcomeEvent(APPROVED)` |
| **17** | `manufacturing` | Confirm carrier handoff (`DISPATCHED`), decrement `FinishedGoodsLot` (supports partial dispatch) | Emit `OrderDispatchedEvent` |
| **18** | `manufacturing` + `notifications` | Verify `dispatchedQty == orderedQty`, close `SalesOrder` & Saga (`COMPLETED`) | Emit `ManufacturingOrderCompletedEvent` |

### 4.4 Saga State-Transition Table

| From State | Trigger / Event | Guard | Local Tx Action | To State | Outbox Event |
|---|---|---|---|---|---|
| `INITIATED` | `SubmitSalesOrderCmd` | Valid SKU, BOM, qty > 0 | Save Order + Saga | `AWAITING_COMMERCIAL_APPROVAL` | `StartWorkflowCommand` |
| `AWAITING_COMMERCIAL_APPROVAL` | `WorkflowOutcomeEvent(APPROVED)` | `correlationId` matches; not deduped | Check stock; reserve or create PR | `MATERIALS_RESERVED` / `AWAITING_PROCUREMENT` | `MaterialsReservedEvent` / `PurchaseRequisitionRaisedEvent` |
| `AWAITING_COMMERCIAL_APPROVAL` | `WorkflowOutcomeEvent(REJECTED)` | `correlationId` matches | Reject Order, close Saga | `CANCELLED` | `SalesOrderRejectedEvent` |
| `AWAITING_PROCUREMENT` | `GoodsReceiptRecordedEvent` | `availableQty >= requiredQty` | Atomic `StockReservation` | `MATERIALS_RESERVED` | `MaterialsReadyEvent` |
| `MATERIALS_RESERVED` | `ScheduleProductionCmd` | Dept/Team active (`OS-DEC-07`) | Create `ProductionWorkOrder` | `PRODUCTION_SCHEDULED` | `ProductionScheduledEvent` |
| `PRODUCTION_SCHEDULED` | `StartProductionCmd` | WorkOrder `SCHEDULED` | Mark `IN_PROGRESS` | `IN_PRODUCTION` | `ProductionStartedEvent` |
| `IN_PRODUCTION` | `CompleteBatchCmd` | `producedQty > 0` | Record yield/scrap | `AWAITING_QC` | `ProductionBatchCompletedEvent` |
| `AWAITING_QC` | `WorkflowOutcomeEvent(APPROVED)` | `qcResult == PASS` | Credit `FinishedGoodsLot` | `QC_PASSED` | `QualityPassedEvent` |
| `AWAITING_QC` | `WorkflowOutcomeEvent(REWORK)` | `reworkCount < maxRework` | Create rework WorkOrder | `REWORK_IN_PROGRESS` | `QualityReworkRequestedEvent` |
| `AWAITING_QC` | `WorkflowOutcomeEvent(REJECTED)` | `qcResult == FAIL` | Record scrap, evaluate replacement | `FAILED_QC_COMPENSATION` | `QualityFailedEvent` |
| `QC_PASSED` | `ConfirmDispatchCmd` | `dispatchQty <= availableLotQty` | Deduct `FinishedGoodsLot` | `PARTIALLY_DISPATCHED` / `COMPLETED` | `OrderDispatchedEvent` / `ManufacturingOrderCompletedEvent` |
| Any Non-Terminal | `CancelOrderCmd` | Authorized Org Admin | Release unconsumed reservations, cancel open workflows | `CANCELLED` | `ManufacturingOrderCancelledEvent` |

### 4.5 Manufacturing Business Invariants & Recovery (`CR-18` — All 19 Cases)

| # | Invariant / Scenario | Enforcement & Recovery / Consistency Behavior |
|---|---|---|
| 1 | **Partial Purchase Receipts** | `GoodsReceipt` records incremental quantities against PO/PR; `InventoryLedger.available` increases per receipt; Saga stays `AWAITING_PROCUREMENT` until cumulative available >= required |
| 2 | **Duplicate Receipts** | Idempotency key `(tenant_id, receipt_reference_no)` unique constraint rejects duplicate GRN (`409 Conflict`) without double-crediting stock |
| 3 | **Inventory Reservations** | `SELECT ... FOR UPDATE` on `InventoryLedger` row (ascending SKU UUID order); `available -= qty`, `reserved += qty` atomically |
| 4 | **Insufficient Stock** | Reservation fails cleanly without negative `available`; Saga branches to `AWAITING_PROCUREMENT` (`PurchaseRequisition`) |
| 5 | **Reservation Expiration** | `StockReservation.expires_at` monitored by sweeper; expired unconsumed reservations release `reserved -> available` and flag Saga `RESERVATION_EXPIRED` for re-reservation |
| 6 | **Work Order Cancellation** | Allowed only before completion; unconsumed raw material reservations are released back to `available` in the same local ACID Tx |
| 7 | **Partial Production** | `ProductionWorkOrder` tracks `target_qty` vs `completed_qty`; multiple `ProductionBatch` records accumulate toward target |
| 8 | **Production Yield** | `input_qty == good_qty + scrap_qty + rework_qty` enforced at batch close |
| 9 | **Scrap** | `scrap_qty` written off via immutable `InventoryLedger` `SCRAP_WRITEOFF` entry; triggers shortage check if remaining target cannot be met |
| 10 | **Rework** | `rework_qty` creates child rework batch without re-reserving already-consumed base components (consumes only additional rework materials if needed) |
| 11 | **Quality Inspection** | Every batch requires `QualityInspection` record linked to `workflowruntime` instance before moving to `FinishedGoodsLot` |
| 12 | **Rejected Goods** | Failed lots marked `QUARANTINED` / `SCRAPPED`; never enter `READY_FOR_DISPATCH` finished goods pool |
| 13 | **Finished Goods Inventory** | Credited only on `QC PASS`; tracked separately from raw material ledger |
| 14 | **Lot & Serial Traceability** | Every `FinishedGoodsLot` links `work_order_id`, `batch_id`, `qc_inspection_id`, and consumed raw material `lot_numbers` |
| 15 | **Partial Dispatch** | `DispatchOrder` may ship subset of `SalesOrder.ordered_qty`; `SalesOrder` moves to `PARTIALLY_DISPATCHED` until `dispatched_qty == ordered_qty` |
| 16 | **Duplicate Dispatch** | Unique `(tenant_id, dispatch_idempotency_key)` prevents double-shipment and double-deduction of `FinishedGoodsLot` |
| 17 | **Customer Order Cancellation** | Releases unconsumed reservations, emits Outbox `CancelWorkflowCommand` for open approval/QC workflows, marks unshipped WIP as `CANCELLED_SALVAGE` |
| 18 | **Compensation Failure** | Failed compensation step retries via Outbox; if exhausted, Saga enters `COMPENSATION_FAILED` (`DEAD_LETTER` alert to Org Admin for manual reconciliation) |
| 19 | **Reconciliation** | Periodic/on-demand reconciliation job verifies `Ledger Balance == SUM(Immutable Ledger Entries)` and `SalesOrder.dispatched_qty == SUM(DispatchOrders.qty)` |

### 4.6 Failure & Recovery Sequence Diagram

```mermaid
sequenceDiagram
    participant Admin as Org Admin / Production
    participant MFG as ManufacturingOrderSaga
    participant Outbox as Transactional Outbox
    participant WFR as WorkflowRuntime

    Admin->>MFG: Submit Sales Order (10,000 Fans)
    MFG->>Outbox: Tx1: Save Order + Saga + StartWorkflowCommand
    Outbox-->>WFR: Async Start Commercial Approval Workflow
    WFR->>Outbox: Tx2: WorkflowOutcomeEvent(APPROVED)
    Outbox-->>MFG: Tx3: Dedup + Check Inventory -> Shortage -> PR Command
    Outbox-->>WFR: Start Procurement Workflow
    WFR->>Outbox: Tx4: WorkflowOutcomeEvent(APPROVED)
    Outbox-->>MFG: Tx5: Reserve Stock & Start Production
    Admin->>MFG: Complete Batch -> Trigger QC Workflow via Outbox
    alt QC Rework Required
        WFR->>Outbox: WorkflowOutcomeEvent(REWORK)
        Outbox-->>MFG: Tx6: Transition to REWORK_IN_PROGRESS
    else QC Rejected (Scrap)
        WFR->>Outbox: WorkflowOutcomeEvent(REJECTED / FAIL)
        Outbox-->>MFG: Tx6: Record Scrap + Compensation / Replacement Batch
    end
    Outbox-->>MFG: Tx7: Credit FinishedGoods -> Dispatch -> COMPLETED
```
