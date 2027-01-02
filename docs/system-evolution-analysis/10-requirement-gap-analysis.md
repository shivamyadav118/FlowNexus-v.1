# 10 — Requirement Gap Analysis Matrix

| Requirement | Existing implementation | Evidence | Status | Gap | Recommended change | Priority | Risk |
|---|---|---|---|---|---|---|---|
| Multi-tenant isolation & Auth | JWT + `TenantContext` + `TNTxx` seq + `Scope` | `SecurityConfig`, `IdentityUserService`, `V27` | **Fully Implemented** | None | Keep as-is | P0 | Low |
| Org Structure (BU/Branch/Loc/Dept/Team) | `StructureCatalogService`, `OrganizationStructureService` | `V21`, `V22`, `PhaseP1OrganizationStructureTest` | **Fully Implemented** | Sub-departments (`parent_department_id`) not yet modeled | Add `parent_department_id` in `V28` | P2 | Low |
| Reporting Hierarchy | Deferred by `OS-DEC-09` | `FLOWNEXUS-ARCHITECTURE-DECISION-REGISTER.md` | **Not Implemented** | Requires Product Owner approval of `OS-DEC-09` | Await PO sign-off before adding `reporting_lines` | P2 | Medium |
| Personalized Workspace & Dynamic Nav | `DashboardEngineService` + `DashboardWidgetDataProvider` | `V24`, `DynamicDashboardPanel.tsx` | **Partially Implemented** | Sidebar navigation is still role-tab based | Add Workspace Layout & Capability Registry | P2 | Low |
| Generic Workflow & Approvals | Designer + Runtime + `ALL`/`ANY_ONE` + SLA | `V3`–`V6`, `V19`, `WorkflowRuntimeService` | **Fully Implemented** | Position/hierarchy routing & delegation | Extend routing resolver after `OS-DEC-09` | P2 | Medium |
| Common Business Applications | Dynamic `WorkflowFormField` + Draft/Submit | `WorkflowDefinitionController`, `EmployeeDashboard` | **Foundation Available** | Pre-built Leave/Asset/Purchase template catalog | Seed tenant-optional workflow templates | P3 | Low |
| Manufacturing Core (10,000 Fans MVP) | SKU, BOM, SalesOrder, Saga, PR/GRN, WO, Batch, QC, FG, Dispatch | `V25`, `ManufacturingService`, `PhaseP4ManufacturingSagaTest` | **Fully Implemented** | Customer invoicing, costing/GL, suppliers, machines | Extend in Phase 4B (`V28+`) per `MFG-DEC-*` | P2 | Medium |
| Business Operation & Capability Registry | Direct service calls & `DashboardWidgetDataProvider` | `ManufacturingController`, `DashboardEngineService` | **Not Implemented** | No central `BusinessOperationRegistry` metadata table | Add `@BusinessOperation` registry in `sharedkernel`/core | P1 | Low |
| AI-Assisted Configuration | Upload -> Proposal -> Human Approval -> Port Publish | `V23`, `AiConfiguratorService`, `PhaseP2AiConfiguratorTest` | **Partially Implemented** | Uses deterministic parser; live LLM adapter optional | Plug in `AiModelProvider` + Capability Registry validation | P2 | Medium |
| Reporting & Export (CSV/XLSX/PDF/Async) | Allowlisted queries + POI/OpenPDF + async worker | `V26`, `ReportingService`, `PhaseP5ReportingExportTest` | **Fully Implemented** | None | Keep as-is | P1 | Low |
