# 11 — Code Reusability Matrix

| Module / Component | Reference | Classification | Reason & Required Changes | Complexity |
|---|---|---|---|---|
| `sharedkernel` | `TenantContext`, `OutboxEnvelope`, `EmailDispatchService` | **KEEP** | Pure, ArchUnit-verified cross-cutting contracts | Low |
| `platform` & `identity` | `PlatformOrganizationService`, `IdentityUserService`, `SecurityConfig` | **KEEP** | Production-ready auth, `TNTxx` user codes, RBAC & scopes | Low |
| `notifications`, `audit`, `sla`, `attachments`, `billing` | `OutboxDispatcher`, `AuditService`, `SlaService` | **KEEP** | Verified 3-phase Outbox, append-only audit, SLA | Low |
| `reportingexport` | `ReportingService`, `ReportQueryService`, `ReportExportWorker` | **KEEP** | Verified allowlisted queries, CSV/XLSX/PDF, live role re-check | Low |
| `organization` | `OrganizationStructureService`, `StructureCatalogService` | **EXTEND** | Add `parent_department_id` (sub-depts) & `OS-DEC-09` reporting lines | Medium |
| `workflowdefinition` & `workflowruntime` | `WorkflowGraphValidator`, `WorkflowRuntimeService` | **EXTEND** | Add position/hierarchy approver resolution & task delegation | Medium |
| `dashboardengine` | `DashboardEngineService`, `DashboardWidgetDataProvider` | **EXTEND** | Add dynamic workspace navigation & personalized role/dept layouts | Medium |
| `manufacturing` | `ManufacturingService`, `ManufacturingOrderSagaHandler` | **EXTEND** | Add Work Centers, Machine Allocation, Suppliers/POs, Cost Sheets | High |
| `aiconfigurator` & `documentintelligence` | `AiConfiguratorService`, `DocumentIntelligenceService` | **EXTEND** | Bind AI workflow generation strictly to `BusinessOperationRegistry` | Medium |
| `BusinessOperationRegistry` | *New* | **BUILD NEW** | Central metadata registry for AI capability mapping & dynamic UI actions | Medium |
