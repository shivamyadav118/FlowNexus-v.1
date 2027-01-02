# 01 — Existing System Overview

**Project:** FlowNexus (`E:\Nexora v.1`)  
**Architecture Style:** Multi-Tenant Modular Monolith (Spring Boot 3.3.5 + React 18 SPA)  
**Database Baseline:** PostgreSQL 16.14 + Flyway (`V1`–`V27`)

## 1. Current Capabilities Implemented
FlowNexus is an operational multi-tenant enterprise workflow, organization, manufacturing, AI configuration, dashboard, and reporting platform with:
- **Platform Control Plane (`platform`, `billing`):** Organization onboarding, activation tokens, suspension/reactivation, controlled support access, subscription management, and platform telemetry.
- **Identity & RBAC (`identity`):** Strict `SCOPE_PLATFORM` vs `SCOPE_TENANT` isolation, `Organization Code + User ID (TNT01/TNT02...) + Password` tenant login, email verification, custom tenant roles/permissions, and department/org scope enforcement.
- **Organization Structure (`organization`):** Business Units, Branches, Locations, Departments, Department–Location M:N, Teams, Designations (non-RBAC `LLD-02 v1.5`), Employee lifecycle, and atomic transfers (`OS-DEC-06`).
- **Workflow & SLA (`workflowdefinition`, `workflowruntime`, `sla`, `attachments`):** Visual stage/condition/parallel (`ALL` & `ANY_ONE`) workflow designer, graph validation, immutable published version deep-copy, atomic task claiming, reassignment, SLA tracking, and HMAC-signed attachments.
- **AI Configuration (`documentintelligence`, `aiconfigurator`):** Document upload/chunking, immutable AI proposals, human review/approval gates, and publication via generic `sharedkernel.ai` ports.
- **Dashboard Engine (`dashboardengine`, `dashboards`):** Read-only `DashboardWidgetDataProvider` SPI with `OrgWidgetDataProvider`, `WorkflowWidgetDataProvider`, `SlaWidgetDataProvider`, and `MfgWidgetAdapter`.
- **Manufacturing MVP (`manufacturing`):** SKU/BOM catalog, Sales Orders, `ManufacturingOrderSaga` (`CR-18` invariants), `PESSIMISTIC_WRITE` stock reservations, PR/GRN, Work Orders, Production Batches, QC, Finished Goods Lots, Partial/Idempotent Dispatch, and Ledger Reconciliation.
- **Reporting & Export (`reportingexport`):** Allowlisted parameterized queries, CSV (formula-injection safe), streaming XLSX (`SXSSFWorkbook`), paginated PDF (`OpenPDF`), async lease-protected export jobs, and scheduled email delivery.
- **Notifications & Outbox (`notifications`, `sharedkernel.mail`):** 3-phase Transactional Outbox (`FOR UPDATE SKIP LOCKED` + lease + jittered retry + DLQ + consumer dedup) and dual email provider (`dev` SMTP / `prod` Brevo REST API).
