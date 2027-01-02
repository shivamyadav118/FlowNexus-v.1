# 04 — Backend Architecture

## 1. Module Dependency & Boundary Diagram
```mermaid
flowchart TD
    APP["FlowNexusApplication"] --> PLAT["platform"]
    APP --> ID["identity"]
    APP --> ORG["organization"]
    APP --> WFD["workflowdefinition"]
    APP --> WFR["workflowruntime"]
    APP --> SLA["sla"]
    APP --> DOC["documentintelligence"]
    APP --> AI["aiconfigurator"]
    APP --> DASH["dashboardengine (SPI)"]
    APP --> MFG["manufacturing"]
    APP --> REP["reportingexport"]

    ORG --> ID
    WFD --> ORG
    WFR --> WFD
    WFR --> ORG
    SLA --> WFR
    AI --> DOC
    MFG --> ORG
    MFG --> WFR
    MFG --> DASH
    WFR --> DASH
    ORG --> DASH
    SLA --> DASH
    REP --> ORG
    REP --> WFR
    REP --> SLA
    REP --> MFG
    REP --> PLAT
```

## 2. Module-by-Module Classification
| Module | Key Classes | Execution Flow & Boundaries | Status |
|---|---|---|---|
| `sharedkernel` | `TenantContext`, `AuthorizationEvaluator`, `OutboxEnvelope`, `OutboxEventHandler`, `EmailDispatchService`, `GlobalExceptionHandler`, `HealthController` | Pure shared contracts; zero dependencies on `modules` or `spring-data-jpa` (`ModuleBoundaryTest`) | **Production-Ready (REUSE)** |
| `platform` | `PlatformController`, `PlatformOrganizationService`, `SupportAccessController`, `SupportAccessService` | Manages org lifecycle, sequential `TNTxx` activation, support access | **Production-Ready (REUSE)** |
| `identity` | `AuthController`, `RbacController`, `SecurityConfig`, `JwtAuthenticationFilter`, `IdentityUserService` | Stateless JWT + refresh cookies, `TNT01`+ user code seq, RBAC roles/scopes | **Production-Ready (REUSE)** |
| `organization` | `OrganizationController`, `StructureCatalogController`, `EmployeeController`, `DesignationController`, `OrganizationStructureService`, `EmployeeTransferService` | BU/Branch/Location/Dept/Team/Designation + atomic transfers | **EXTEND** (for sub-depts & `OS-DEC-09` reporting hierarchy) |
| `workflowdefinition` | `WorkflowDefinitionController`, `WorkflowDefinitionService`, `WorkflowGraphValidator` | Draft/version/stage/condition/form CRUD + publish deep-copy | **REUSE / EXTEND** (for position/hierarchy routing) |
| `workflowruntime` | `WorkflowRuntimeController`, `QueueController`, `WorkflowRuntimeService`, `ConditionEvaluator`, `WorkflowOutcomeEvent` | Version-pinned instances, atomic claim, parallel `ALL`/`ANY_ONE`, Outbox outcome events | **REUSE / EXTEND** (for delegation) |
| `sla` | `SlaController`, `SlaService`, `SlaWidgetDataProvider` | Task SLA policies, reminders, breach tracking | **Production-Ready (REUSE)** |
| `notifications` | `NotificationController`, `NotificationService`, `OutboxDispatcher`, `OutboxClaimService`, `OutboxAckService`, `OutboxConsumerDeduplicationService` | 3-phase Outbox (`FOR UPDATE SKIP LOCKED` + lease + DLQ + dedup) | **Production-Ready (REUSE)** |
| `documentintelligence` | `DocumentIntelligenceController`, `DocumentIntelligenceService` | Document upload, chunking, extraction | **Production-Ready (EXTEND)** |
| `aiconfigurator` | `AiConfiguratorController`, `AiConfiguratorService` | Immutable proposals, human review/approval, generic publication ports | **EXTEND** (wire live LLM provider) |
| `dashboardengine` | `DashboardEngineController`, `DashboardEngineService`, `DashboardWidgetDataProvider` | Acyclic SPI engine + permission-filtered widgets | **EXTEND** (add personalized workspace layout) |
| `manufacturing` | `ManufacturingController`, `ManufacturingService`, `ManufacturingOrderSagaHandler`, `MfgWidgetAdapter` | 15-table MVP + `CR-18` Saga + reconciliation | **EXTEND** (costing, machines, suppliers/POs) |
| `reportingexport` | `ReportingController`, `ReportingService`, `ReportQueryService`, `ReportExportRenderer`, `ReportExportWorker` | Allowlisted queries, CSV/XLSX/PDF, async lease-protected worker | **Production-Ready (REUSE)** |
| `audit`, `attachments`, `billing` | `AuditService`, `AttachmentService`, `BillingController` | Append-only audit, HMAC signed attachments, SaaS billing | **Production-Ready (REUSE)** |
