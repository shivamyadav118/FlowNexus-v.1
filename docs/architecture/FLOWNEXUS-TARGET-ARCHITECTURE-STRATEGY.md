# FlowNexus — Target Architecture Strategy & Deep-Dive Analysis

**Reference Vision:** `FlowNexus_Previous_Chat.pdf`  
**Date:** 2026-12-29

---

## 1. Critical Architectural Deep-Dives (Phase 5)

### A. AI Organization Configuration Architecture
- **Current Foundation:** `0` AI/LLM classes, `0` document parsers (PDF/DOCX/XLSX/OCR), `0` MongoDB integration. `AttachmentService` only tracks metadata.
- **Required Separation of Concerns:**
  1. **Document Ingestion & Storage (`MongoDB` + Object Storage):** Store raw uploaded SOPs/org-charts/policies (binary in S3/R2, metadata + extracted text/pages/bounding-box citations in MongoDB `org_documents` & `document_extractions` collections).
  2. **AI Orchestration Service:** Calls LLM (e.g., Gemini/OpenAI) with strict JSON Schema / structured output, mapping extracted concepts **strictly** to supported FlowNexus primitives (Departments, Roles, Permissions, Workflow Definitions, Approval Rules, Dashboard Widgets). Unmapped business capabilities must be flagged as `UNSUPPORTED_CAPABILITY` rather than hallucinated.
  3. **Draft Proposal & Deterministic Validator (`PostgreSQL`):** Persist AI-generated proposals as `OrgConfigProposal` (`DRAFT` -> `VALIDATED` -> `APPROVED` -> `PUBLISHED`), validated by deterministic backend validators (`WorkflowGraphValidator`, `RoleScopeValidator`) before an Org Admin reviews, edits, and clicks Publish.

### B. Dynamic Organization Architecture
- **Current State:** `Department` + `Team` + `Designation` (`V17`–`V18`). `OrganizationSettings` has a core-config approval gate.
- **Gap:** Cannot model multi-plant manufacturing (`BusinessUnit`, `Branch`, `Location`, `DepartmentLocation`, sub-departments, reporting hierarchy).
- **Authorization Rule Preserved:** `AuthorizationScopeEvaluator` already decouples `Department` membership from RBAC permissions (`TenantUserRole` + `TenantUserRoleScope`). Extending `ScopeType` cleanly preserves this invariant so display names never grant permissions.

### C. Dynamic Dashboard Architecture
- **Current State:** `DashboardController` hardcodes `@PreAuthorize("hasAuthority('ROLE_TENANT_ORG_ADMIN')")` and `ROLE_TENANT_DEPT_MANAGER` and returns fixed JSON maps.
- **Target:** Replace hardcoded role endpoints with a **Dynamic Dashboard Engine**:
  - **Widget Registry:** Catalog of typed widgets (e.g., `TASK_INBOX`, `SALES_ORDERS_SUMMARY`, `BOM_SHORTAGES`, `WORK_ORDER_PROGRESS`, `QC_DEFECTS`, `DISPATCH_QUEUE`, `MY_APPLICATIONS`), each declaring required `Permission` codes.
  - **Operation Registry:** Permission-gated actions rendered dynamically and enforced server-side by `AuthorizationEvaluator`.
  - **Layout & Personalization:** Tenant/role/position-bound `DashboardLayout` + `DashboardWidgetPlacement` stored in PostgreSQL, returning only widgets and data the authenticated user has permission and scope to view.

### D. Generic Workflow Architecture
- **Current State:** Strong versioned definition (`V3`, `V19`), graph validator, dynamic form fields, conditional routing, and `ALL`/`ANY_ONE` parallel splits (`V4`, `V5`).
- **Gaps:**
  1. `ConditionEvaluator` only evaluates a single `field op literal` predicate; manufacturing approval matrices require compound expressions (`AND`/`OR`) and context attributes (e.g., `order.totalAmount > 100000 && material.shortage == true`).
  2. No **Domain Event / Trigger Bridge** connecting business entities (e.g., `SalesOrderCreated`, `BomShortageDetected`) to automatic `WorkflowInstance` creation and back to domain state transitions (`onWorkflowCompleted` / `onWorkflowRejected`).
  3. No reusable **Workflow Template** catalog (Leave, Complaint, Resignation, Purchase Approval, Order Fulfillment).

### E. Manufacturing Business Domain Architecture
- **Critical Distinction:** Approving a "Purchase Request" in `WorkflowRuntimeService` does **not** implement Inventory, BOM explosion, Stock reservation, or Purchase Orders.
- **Target Domain Modules (Built incrementally over shared Workflow + RBAC):**
  - `manufacturing-catalog`: Products, Variants, Bill of Materials (`BOM`, `BomItem`).
  - `inventory-procurement`: Warehouses/Locations, Stock levels, Material Requirement Check, Purchase Requests/Orders.
  - `sales-orders`: Customer Orders, Order Line Items, Status tracking across departments ("10,000 Fans Order").
  - `production`: Production Plans, Work Orders, Routing/Operations, Machine/Line Capacity, Operator assignments.
  - `quality`: Inspection Checklists, QC Tasks, Defect Logs, Release/Rework approvals.
  - `dispatch-invoicing`: Ready-to-dispatch shipments, Delivery tracking, Customer Invoices (separate from SaaS `modules/billing`).

---

## 2. Architectural Alternatives Evaluation (Phase 6)

| Criterion | Option A: Continue As-Is | **Option B: Refactor Selected + Build New (Recommended)** | Option C: Partial Redesign | Option D: Major Rewrite |
| :--- | :--- | :--- | :--- | :--- |
| **Summary** | Keep all 11 modules unchanged, bolt on AI & manufacturing. | Keep `sharedkernel`, `identity`, `platform`, `audit`, `sla`, `billing`; refactor `organization`, `workflow*`, `notifications`, `attachments`; replace `dashboards`; build AI, MongoDB, and Manufacturing modules. | Replace `organization`, `workflow*`, `dashboards`, `identity` scopes. | Rewrite backend & frontend from scratch. |
| **Reuse of Verified Code** | High, but propagates dashboard/org limits. | **Optimal** — reuses all 106 passing tests, JWT/RBAC, V1–V19 migrations, and Dual Email. | Medium — loses tested workflow/RBAC work. | Zero — discards months of verified work. |
| **Data & Tenant Isolation** | Preserved, but `dashboards` stays role-hardcoded. | **Preserved & strengthened** with composite FKs + ArchUnit rules. | Risk of regression during rewrite. | High risk of new security bugs. |
| **Complexity & Risk** | Low short-term, **High long-term debt**. | **Medium, well-bounded** per phase. | High | Very High |
| **Migration Impact** | Additive only. | Forward-only Flyway (`V20+`) + new MongoDB store. | Breaking schema changes. | Full data loss / rewrite. |

**Recommendation:** **Option B — Refactor Selected Modules & Build New Domain/AI/Dashboard Capabilities** within the existing **Spring Boot Modular Monolith** (enforced by `ModuleBoundaryTest`), adding **MongoDB** specifically for unstructured document intelligence while keeping **PostgreSQL 16** as the transactional system of record.

---

## 3. Target Architecture Proposal (Phase 7)

```mermaid
flowchart LR
    Web["React 18 Web / Future React Native"] --> API["Spring Boot API Gateway / Security Filter (JWT + TenantContext)"]

    subgraph Core_Kept["KEPT Modules (PostgreSQL)"]
        ID["identity (RBAC + Scopes)"]
        PLAT["platform (Onboarding & Support)"]
        AUD["audit (Immutable Log)"]
        SLA["sla"]
        BILL["billing (SaaS)"]
    end

    subgraph Refactored["REFACTORED Modules (PostgreSQL)"]
        ORG["organization (LLD-03 Hierarchy + Transfers)"]
        WFD["workflowdefinition (Templates + GraphValidator)"]
        WFR["workflowruntime (Domain Triggers + Compound Rules)"]
        NOTIF["notifications (Scheduled Outbox Worker)"]
        ATT["attachments (Object Storage)"]
    end

    subgraph Built_New["NEW Modules"]
        DOC["doc-intelligence (PDF/DOCX/XLSX + OCR -> MongoDB)"]
        AI["ai-configurator (Proposals -> Admin Review -> Publish)"]
        DASH["dashboard-engine (Widget & Operation Registry)"]
        MFG["manufacturing (Catalog/BOM, Inventory, Sales, Production, QC, Dispatch)"]
    end

    API --> Core_Kept
    API --> Refactored
    API --> Built_New
    DOC --> Mongo[(MongoDB: Docs & Extractions)]
    AI --> DOC
    AI --> ORG
    AI --> ID
    AI --> WFD
    AI --> DASH
    MFG --> WFR
    DASH --> ID
    DASH --> MFG
    DASH --> WFR
```

### Data Storage Strategy
- **PostgreSQL 16 (Transactional System of Record):** Tenants, Identity/RBAC, Organization Structure, Workflow Definitions/Instances/Tasks, SLA, Audit, Outbox, Dashboard Layouts, and all Manufacturing transactional entities (BOM, Stock, Sales Orders, Work Orders, QC, Dispatch, Invoices).
- **MongoDB (Document & AI Intelligence Store):** Raw extracted document text, page/section chunks, OCR outputs, AI extraction intermediate payloads, prompt/response traces, and source-citation mappings linked by `tenantId` and `proposalId`.
