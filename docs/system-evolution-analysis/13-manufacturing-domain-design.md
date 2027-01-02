# 13 — Manufacturing Domain Design (10,000 Fans Validation)

## 1. End-to-End 10,000 Fans Lifecycle (Current vs Extended)
```mermaid
flowchart LR
    SO["1. SalesOrder (10,000 Fans)"] --> CA["2. Commercial Approval (Workflow)"]
    CA --> INV["3. BOM & Stock Check (PESSIMISTIC_WRITE)"]
    INV -- Shortage --> PR["4. PurchaseRequisition & Partial GRN"]
    PR --> RES["5. Atomic StockReservation"]
    INV -- Available --> RES
    RES --> WO["6. WorkOrders & Batches (Yield/Scrap/Rework)"]
    WO --> QC["7. QC Inspection (PASS/REWORK/FAIL)"]
    QC -- PASS --> FG["8. FinishedGoodsLot (Traceable)"]
    FG --> DISP["9. Partial/Idempotent Dispatch & Reconciliation"]
```

## 2. Existing vs Planned Extensions
- **Already Implemented (`V25`, `ManufacturingService`):** SKU/UOM/BOM, SalesOrder, `ManufacturingOrderSaga`, `PESSIMISTIC_WRITE` reservations, PR & partial/duplicate GRN, WorkOrders, Batches (`input == good + scrap + rework`), QC (`PASS`/`REWORK`/`FAIL`), FinishedGoodsLots, Partial/Idempotent Dispatch, Order Cancellation, and Ledger Reconciliation.
- **Planned Extensions (`V28+`, subject to `MFG-DEC-01`–`04`):** Supplier master & POs, Work Centers & Machine Allocation, Estimated vs Actual Costing, and Customer Invoicing linkage.
