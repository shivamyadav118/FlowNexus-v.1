# 14 — Workflow & Personalized Dashboard Design

## 1. Generic Workflow & Common Application Engine
- **Already Implemented:** `WorkflowDefinition` + `WorkflowGraphValidator` + `WorkflowRuntimeService` (`START`, `FORM`, `HUMAN_TASK`, `APPROVAL`, `CONDITION`, `PARALLEL_SPLIT`, `JOIN`, `END`, `ALL` and `ANY_ONE` parallel joins, SLA trackers, Outbox outcome events).
- **Recommended Extension:**
  - Seed tenant-optional application templates (Leave, Asset Request, Purchase Request, Internal Approval) using existing `WorkflowDefinition` + `WorkflowFormField`.
  - Add Position / Reporting-Hierarchy resolver (`OS-DEC-09`) and temporary Task Delegation (`delegated_to_user_id` with audit trail).

## 2. Personalized Dashboard & Operation Registry
- **Already Implemented (`V24`):** `DashboardDefinition`, `DashboardWidget`, `DashboardWidgetDataProvider` SPI (`ORG_STRUCTURE_KPI`, `WORKFLOW_KPI`, `SLA_COMPLIANCE_KPI`, `MFG_OPERATIONS_KPI`), permission-filtered rendering.
- **Recommended Extension:**
  - Introduce `BusinessOperationRegistry` (operation ID, required permission, responsible dept/role, backend service bean/method, audit policy) so dashboards and AI workflows bind to verified backend capabilities without hardcoding UI shortcuts.
