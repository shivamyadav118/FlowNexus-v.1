# 09 — Existing Feature Inventory

| Domain | Implemented Features (Source-Verified) |
|---|---|
| **Platform & Onboarding** | Org registration, activation tokens, sequential `TNT01`/`TNT02` Org Admin creation, custom password activation form, suspension, support access, SaaS billing |
| **Org Structure & HR** | Business Units, Branches, Locations, Departments, Dept–Location M:N, Teams, Designations (`LLD-02 v1.5`), Employee invitations, deactivation/reactivation, atomic transfers |
| **RBAC & Identity** | Org-defined roles, permissions, org/dept/owned scopes, JWT + refresh token rotation, email verification, password reset |
| **Workflow & SLA** | Visual stage/condition/parallel (`ALL`/`ANY_ONE`) designer, graph validator, publish deep-copy, runtime instances, role queues, atomic claim, reassignment, SLA breach tracking, attachments |
| **AI Configurator** | Document upload/chunking, immutable AI proposals, human review/approval, publication via generic ports |
| **Dashboard Engine** | `DashboardWidgetDataProvider` SPI + `ORG_STRUCTURE_KPI`, `WORKFLOW_KPI`, `SLA_COMPLIANCE_KPI`, `MFG_OPERATIONS_KPI` |
| **Manufacturing MVP** | UOM, SKU, BOM, SalesOrder, `ManufacturingOrderSaga`, `PESSIMISTIC_WRITE` reservations, PR/GRN, WorkOrders, Batches (yield/scrap/rework), QC, FG Lots, Partial/Idempotent Dispatch, Reconciliation |
| **Reporting & Export** | 13 allowlisted reports, custom definitions, CSV/XLSX/PDF export, async lease-protected worker, schedules |
