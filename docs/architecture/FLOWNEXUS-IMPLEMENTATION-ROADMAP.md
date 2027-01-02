# FlowNexus — Phased Implementation Roadmap

**Baseline:** Existing System Integrity Audit (2026-12-29)  
**Rule:** Sequential dependency order — do not start dependent phases in parallel before prerequisites pass acceptance tests.

---

## Phase Dependency Overview

| Phase | Name | Prerequisites | Key Deliverables |
| :---: | :--- | :--- | :--- |
| **P-0** | **Stabilization & LLD-04 Phase 2B (Workflow Designer UI + Runtime Fixes)** | Current baseline (`V19` complete) | Fix `DEF-P5-02`/`DEF-P5-03`, Outbox `@Scheduled` worker, and build React Workflow Designer & Form Builder UI. |
| **P-1** | **LLD-03 Organization Structure & Transfers** | P-0 | `BusinessUnit`, `Branch`, `Location`, `DepartmentLocation`, sub-departments, `OS-DEC-06` employee transfers, extended RBAC `ScopeType`s (`V20`+). |
| **P-2** | **Dynamic Dashboard Engine & Employee Application Templates** | P-1 | Widget Registry, Operation Registry, permission-driven `DashboardLayout`, React dynamic renderer, Leave/Complaint/Resignation templates. |
| **P-3** | **Object Storage & Document Intelligence (MongoDB)** | P-0 | Binary object storage for `attachments`, MongoDB integration, PDF/DOCX/XLSX parser + OCR pipeline, source traceability store. |
| **P-4** | **AI Organization Configurator** | P-1, P-2, P-3 | LLM extraction pipeline, `OrgConfigProposal` draft/diff/review/approve UI, deterministic validation & transactional publish into `organization`/`identity`/`workflowdefinition`. |
| **P-5** | **Manufacturing Core — Catalog, BOM, Inventory & Purchase Requests** | P-1, P-2 | `Product`, `BOM`, `StockItem`, `MaterialCheck`, `PurchaseRequest` + Workflow Runtime domain triggers. |
| **P-6** | **Manufacturing Operations — Sales Orders, Production, Quality, Dispatch & Invoicing** | P-5 | End-to-end "10,000 Fans Order" lifecycle: `SalesOrder` -> `WorkOrder`/Capacity -> `QualityInspection`/Defects -> `Dispatch` -> `CustomerInvoice`. |
| **P-7** | **React Native Mobile App & Hardening** | P-2, P-6 | Mobile task inbox, operator/supervisor views, QC & dispatch scanning, bearer-token refresh flow. |

---

## Detailed Phase Specifications

### Phase P-0: Stabilization & LLD-04 Phase 2B (Workflow Designer UI)
- **Objective:** Complete the frontend for already-verified LLD-04 backend APIs and close remaining runtime/outbox gaps.
- **Affected Modules:** `workflowruntime`, `notifications`, `apps/web` (`OrgAdminDashboard.tsx`).
- **DB Changes:** None (`V19` already applied).
- **API & Backend Changes:** Fix `DEF-P5-02` (`rejectTask` `IN_PROGRESS` guard order), `DEF-P5-03` (`CONDITION_EXPR_PATTERN` RHS check), add `@Scheduled` outbox retry poller in `NotificationService`.
- **Frontend Changes:** Build Stage Builder, Condition Builder, Dynamic Form Builder, and Dry-Run Validate UI in `OrgAdminDashboard`.
- **Acceptance Criteria:** Org Admin can visually design, validate, publish, and deep-copy a multi-stage conditional/parallel workflow in Chrome; outbox retries failed emails automatically.

### Phase P-1: LLD-03 Dynamic Organization Structure
- **Objective:** Enable manufacturing-grade multi-plant, multi-unit, multi-location hierarchies without hardcoded assumptions (`docs/lld/LLD-03-Organization-Structure/`).
- **Affected Modules:** `organization`, `identity`.
- **DB Changes:** Forward-only Flyway migrations (`V20+`) for `business_units`, `branches`, `locations`, `department_locations`, `parent_department_id`, and transfer history.
- **Security Implications:** Extend `ScopeType` (`BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `TEAM`) with exact-ID matching (`OS-DEC-08`); auto-revoke old scoped grants on transfer (`OS-DEC-06`).
- **Acceptance Criteria:** Manufacturing tenant can model Business Units, Plants/Branches, Locations, and nested Departments; ArchUnit & PostgreSQL isolation tests pass.

### Phase P-2: Dynamic Dashboard Engine & Employee Applications
- **Objective:** Replace static role-hardcoded dashboards with a permission- and widget-driven Dashboard Engine.
- **Affected Modules:** `dashboards` (replaced), `apps/web` (`OrgAdminDashboard`, `DeptManagerDashboard`, `EmployeeDashboard`).
- **DB Changes:** `dashboard_widgets`, `dashboard_layouts`, `dashboard_widget_placements` (tenant-scoped).
- **Security Implications:** Every widget data query and operation registry action enforces `AuthorizationEvaluator` server-side; zero reliance on department display names.
- **Acceptance Criteria:** Two users in different roles/positions receive personalized widget layouts and only authorized operational data; Leave, Complaint, and Resignation templates work for employees.

### Phase P-3: Object Storage & Document Intelligence (MongoDB)
- **Objective:** Enable real binary storage and structured text/table extraction from uploaded org charts, SOPs, and approval matrices.
- **New Modules:** `doc-intelligence` (+ MongoDB connection & S3/R2/disk storage adapter in `attachments`).
- **Security Implications:** Strict `tenantId` partitioning on MongoDB collections and object-storage key prefixes; malware/size validation before parsing.
- **Acceptance Criteria:** Uploading PDF/DOCX/XLSX persists binary safely, extracts text/sections into MongoDB with page citations, and enforces cross-tenant 404 isolation.

### Phase P-4: AI Organization Configurator
- **Objective:** Translate uploaded documents into validated, admin-approved FlowNexus configurations.
- **New Modules:** `ai-configurator`.
- **Workflow:** Document extraction -> LLM structured JSON proposal -> Deterministic validation (`WorkflowGraphValidator`, `RoleScopeValidator`) -> Admin diff/review UI -> Atomic publish (`WF-DEC`/`OS-DEC` compliant).
- **Security Implications:** AI never bypasses RBAC or Core Config approval; unsupported capabilities are surfaced as warnings rather than hallucinated; full prompt/citation auditability.
- **Acceptance Criteria:** Uploading a sample manufacturing SOP/org-chart produces a valid draft proposal that an Admin reviews, edits, and publishes into live Departments, Roles, and Workflows.

### Phases P-5 & P-6: Manufacturing Domain Modules
- **Objective:** Deliver real operational domain models connected to `workflowruntime` (`10,000 Fans Order`).
- **P-5:** `Product`, `BOM`, `Inventory`/`Stock`, `MaterialRequirementCheck`, `PurchaseRequest` (with compound `ConditionEvaluator` rules).
- **P-6:** `SalesOrder`, `CostEstimation`, `ProductionPlan`/`WorkOrder`/`Capacity`, `QualityInspection`/`Defect`, `Dispatch`/`Delivery`, `CustomerInvoice`.
- **Acceptance Criteria:** End-to-end "10,000 Fans Order" flows from Sales -> Inventory/BOM -> Finance -> Management -> Production -> Quality -> Dispatch/Invoice with tenant-isolated, permission-scoped visibility at every step.

### Phase P-7: React Native Mobile Client
- **Objective:** Deliver mobile task inbox, supervisor/operator views, and QC/dispatch actions over existing REST/JWT APIs.
- **Prerequisites:** P-2 and P-6 APIs stable; mobile bearer refresh-token endpoint verified (`AuthController`).
