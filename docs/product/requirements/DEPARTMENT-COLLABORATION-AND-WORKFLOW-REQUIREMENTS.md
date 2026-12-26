# FlowNexus — Department Collaboration & Manufacturing Workflow Requirements

- **Document:** `docs/product/requirements/DEPARTMENT-COLLABORATION-AND-WORKFLOW-REQUIREMENTS.md`
- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Date:** 2026-12-26
- **Rule:** All workflows below are **tenant-configurable examples** for Apex Electricals; none may be hardcoded in application code.

---

## 1. Inter-Department Collaboration Model
Departments collaborate strictly through **published workflow transitions and role queues** — never via unrestricted cross-department data access:
- **Routing:** Each `WorkflowPhase` targets a specific `targetDepartmentId` + `targetRoleCode` (`WorkflowTask` starts in `QUEUED`).
- **Atomic Claim:** Eligible users in the target department/role claim the task (`QUEUED → CLAIMED`) via optimistic/atomic DB update (`WorkflowTaskRepository.claimQueuedTask`).
- **Actions:** `Approve` (advances to next phase/condition), `Reject` (terminates workflow with reason/explanation), `Send Back` (returns to requester with SLA clock continuing), `Reassign` (Dept Manager reassigns within scope).
- **Notifications, Attachments & Audit:** In-app + Outbox notifications on handoffs and completion; signed-URL attachments (`AttachmentController`); immutable `WorkflowInstanceHistory` + `AuditEvent` trail.

---

## 2. Five Reference Manufacturing Workflows (Configurable via Designer)

### Workflow A — Finished Goods Dispatch
- **Initiator:** Ceiling Fan Production Supervisor (`FORM`: `product_line`, `batch_no`, `quantity`, `order_ref`, `invoice_amount`)
- **Flow:** `Quality Control` (`APPROVAL`: QC Inspection) → `Stores and Warehouse` (`HUMAN_TASK`: Stock/Batch Verification) → `Sales and Order Management` (`APPROVAL`: Order Verification) → `CONDITION` (`invoice_amount >= 100000`) → [`Finance` (`APPROVAL`: Credit/Finance Clearance)] → `Dispatch and Logistics` (`HUMAN_TASK`: Dispatch & Waybill) → `END` (Requester Completion Notification).

### Workflow B — Raw Material Shortage
- **Initiator:** Production Supervisor / Operator (`FORM`: `material_name`, `requested_qty`, `stock_available`, `estimated_budget`)
- **Flow:** `Stores and Warehouse` (`HUMAN_TASK`: Verify Stock) → `CONDITION` (`stock_available == "NO"`) → `Purchase` (`HUMAN_TASK`: Procurement & Quote) → `CONDITION` (`estimated_budget >= 50000`) → [`Finance` (`APPROVAL`: Budget Approval)] → `Stores and Warehouse` (`HUMAN_TASK`: Goods Receipt Confirmation) → `END` (Production Notification).

### Workflow C — Quality Rejection & Corrective Action
- **Initiator:** Quality Inspector (`FORM`: `batch_id`, `defect_category`, `defect_count`, `qc_report_attachment`)
- **Flow:** `Quality Control` (Record Rejection & Root Cause) → `Production` (`HUMAN_TASK`: Corrective Rework) → `Quality Control` (`APPROVAL`: Reinspection) → `CONDITION` (`reinspection_passed == "YES"`) → `END` *(if passed)* or `Production` (`HUMAN_TASK`: Further Corrective Action / Scrap Approval) → `END`.

### Workflow D — Machine Maintenance
- **Initiator:** Production Operator / Supervisor (`FORM`: `plant_location`, `machine_id`, `severity`, `issue_description`)
- **Flow:** `Maintenance` (`HUMAN_TASK`: Assignment & Inspection) → `Maintenance` (`HUMAN_TASK`: Repair Execution) → `Maintenance` (`APPROVAL`: Safety & Calibration Test) → `Production` (`HUMAN_TASK`: Line Confirmation) → `END`.

### Workflow E — Production Planning
- **Initiator:** Production Manager (`FORM`: `product_line`, `target_month`, `planned_units`, `requires_capex`)
- **Flow:** `PARALLEL_SPLIT` (`ALL` rule): [`Stores and Warehouse` (`HUMAN_TASK`: Material Availability Check) + `Maintenance` (`HUMAN_TASK`: Machine Capacity Check)] → `JOIN` → `CONDITION` (`requires_capex == "YES"`) → [`Finance` (`APPROVAL`: Capex/Plan Approval)] → `Production` (`HUMAN_TASK`: Publish Production Schedule) → `END`.

---

## 3. Workflow Authoring Authority Model
- **Separated Permissions:** `WORKFLOW_DRAFT_CREATE`, `WORKFLOW_DRAFT_EDIT`, `WORKFLOW_VALIDATE`, `WORKFLOW_PUBLISH`, `WORKFLOW_ARCHIVE`.
- **Example:** A Ceiling Fan Production Supervisor granted `WORKFLOW_DRAFT_CREATE` + `WORKFLOW_DRAFT_EDIT` scoped to `Production` can draft Workflow A/D, but **cannot** publish if `WORKFLOW_PUBLISH` is restricted to `ROLE_TENANT_ORG_ADMIN` (or authorized managers).
- **Target Validation:** Every phase's `targetDepartmentId` and `targetRoleCode` is validated server-side against active tenant catalogs.
