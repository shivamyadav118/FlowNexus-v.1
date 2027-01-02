# FlowNexus — Final Module Architecture

**Version:** `2.0`  
**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL`  
**Scope:** 15-Module Modular Monolith, ArchUnit Boundaries, SPI/Port Contracts (`CR-02`, `CR-07`–`CR-10`, `CR-13`, `CR-14`)  
**Date:** `2026-12-29`  
**Baseline:** Verified against `E:\Nexora v.1\apps\api` (11 existing modules + `sharedkernel` + `FlowNexusApplication`)

---

## 1. Architectural Style & Modular Monolith Decision

FlowNexus retains a **strictly modular monolith** (single Spring Boot 3.3.5 / Java 21 deployable, PostgreSQL 16.14 primary store) enforced at test time by ArchUnit (`ModuleBoundaryTest`). Microservices are explicitly rejected at this stage because:
- Single-transaction ACID guarantees are required within bounded contexts (e.g., global lock order for designation/invitation/tenant user, pessimistic workflow instance locking, atomic stock reservation).
- Inter-module async decoupling is achieved cleanly via the Transactional Outbox (`P-0B`) without distributed-broker operational overhead.

---

## 2. Core Invariants (`CR-07`, `CR-08`, `CR-09`, `CR-10`, `CR-13`, `CR-14`)

1. **`sharedkernel` Purity (`CR-08`):** `sharedkernel` contains strictly generic, domain-agnostic primitives (`TenantContext`, `AuthenticatedPrincipal`, `AuthorizationEvaluator`, `PrincipalScope`, `ScopeType`, `RoleConstants`, `EmailProvider`, `EmailDispatchService`, `GlobalExceptionHandler`, `CorrelationIdFilter`, `HealthController`, `DomainEntityRef`, generic `OutboxEvent` envelope). **Prohibited:** `WorkflowOutcomeEvent`, `ManufacturingOrderEvent`, or any business-specific DTOs.
2. **Acyclic Compile-Time Dependencies (`CR-02`, `CR-07`):**
   - `workflowruntime` owns `WorkflowOutcomeEvent` (`workflowruntime.api`) and never depends on `manufacturing`.
   - `manufacturing` owns `ManufacturingOrderEvent` (`manufacturing.api`) and never depends on `dashboard-engine` internals.
3. **Dashboard SPI (`CR-09`, `CR-13`):** `dashboard-engine` (evolving from existing `dashboards`) owns `DashboardWidgetDataProvider` SPI and has **zero** compile-time dependencies on `manufacturing`, `workflowruntime`, `organization`, or `sla`. Business modules implement read-only `@Component` adapters wired at `app-bootstrap`. `DashboardWidgetDataProvider` SPI MUST be delivered in `P-3` before `manufacturing` implements its adapter in `P-4` (`CR-13`).
4. **AI Publication Ports (`CR-10`):** `ai-configurator` publishes immutable, human-approved proposals through generic publication ports (`OrganizationStructurePublicationPort`, `WorkflowDefinitionPublicationPort`, `DashboardConfigPublicationPort`) without depending on `dashboard-engine` internals.
5. **Designation Default (`CR-14`):** `organization_settings.designation_enabled` defaults to `FALSE` (`V17__designation_management.sql`).

---

## 3. Authoritative 15-Module Specification & Dependency Matrix

| # | Module | Current Status | Domain Ownership & Owned Tables | Public APIs / Ports / SPI Owned | Implemented SPI | Published / Consumed Events | Allowed Compile-Time Deps | Forbidden Deps |
|---|---|---|---|---|---|---|---|---|
| 1 | `sharedkernel` | **IMPLEMENTED** | None (stateless primitives) | `TenantContext`, `AuthenticatedPrincipal`, `AuthorizationEvaluator`, `EmailProvider`, `DomainEntityRef`, `OutboxEnvelope` | None | Envelope only | None (JDK/Spring/JPA annotations) | All 14 modules; business events |
| 2 | `app-bootstrap` | **IMPLEMENTED** (`FlowNexusApplication`) | None (composition root) | Spring config, `SecurityConfig` wiring, `List<DashboardWidgetDataProvider>` wiring | Wires all SPIs & adapters | None | All modules (wiring only) | Domain entities/business logic |
| 3 | `platform` | **IMPLEMENTED** | `organizations`, `organization_activation_tokens`, `platform_accounts`, `platform_role_assignments`, `support_access_sessions` | `PlatformController`, `SupportAccessController`, `PlatformTenantLifecyclePort` | None | Pub: `TenantProvisionedEvent`, `TenantSuspendedEvent` | `sharedkernel` | `manufacturing`, `workflowruntime`, `ai-configurator`, `dashboard-engine` |
| 4 | `identity` | **IMPLEMENTED** | `tenant_users`, `roles`, `permissions`, `role_permissions`, `tenant_user_roles`, `tenant_user_role_scopes`, `refresh_tokens`, `revoked_tokens`, `password_reset_tokens`, `email_verification_tokens`, `reactivation_challenges` | `AuthController`, `EmailVerificationController`, `RbacController`, `AuthorizationScopeEvaluator`, `RoleQueryPort`, `TenantUserPort` | None | Pub: `UserInvitedEvent`, `UserActivatedEvent`, `UserDeactivatedEvent`, `CoreSecurityConfigChangedEvent`; Con: `TenantProvisionedEvent` | `sharedkernel` | `workflowruntime`, `manufacturing`, `ai-configurator`, `dashboard-engine` |
| 5 | `organization` | **IMPLEMENTED** (BU/Branch/Location in `P-1`) | `organization_settings`, `departments`, `teams`, `designations`, `employee_designation_history`, `invitations`, `membership_history` (+ `P-1`: `business_units`, `branches`, `locations`, `department_locations`) | `OrganizationController`, `DesignationController`, `EmployeeController`, `OrganizationStructurePort`, `OrganizationStructurePublicationPort`, `DesignationQueryPort` | `DashboardWidgetDataProvider` (P-3+) | Pub: `OrganizationStructureChangedEvent`, `DesignationArchivedEvent`; Con: `TenantProvisionedEvent` | `sharedkernel`, `identity` | `workflowruntime`, `manufacturing`, `ai-configurator` |
| 6 | `audit` | **IMPLEMENTED** | `audit_events` | `AuditController`, `AuditRecordPort` | None | Con: All domain audit events | `sharedkernel` | Business module repositories |
| 7 | `notifications` | **IMPLEMENTED** (`Outbox` dispatcher in `P-0B`) | `notifications`, `outbox_events` (+ `P-0B`: `outbox_consumer_dedup`) | `NotificationController`, `NotificationDispatchPort`, `OutboxDispatcher` | None | Pub: `NotificationDispatchedEvent`; Con: `UserInvitedEvent`, `WorkflowTaskAssignedEvent`, `SlaWarningEvent`, `SlaBreachedEvent` | `sharedkernel` | `manufacturing`, `workflowruntime` internals, `dashboard-engine` |
| 8 | `workflowdefinition` | **IMPLEMENTED** (UI Designer in `P-2`/`P-3`) | `workflow_definitions`, `workflow_phases`, `workflow_transitions`, `workflow_form_fields` | `WorkflowDefinitionPort`, `WorkflowDefinitionPublicationPort`, `WorkflowGraphValidator` | None | Pub: `WorkflowPublishedEvent`, `WorkflowArchivedEvent`; Con: `OrganizationStructureChangedEvent` | `sharedkernel`, `organization`, `identity` | `workflowruntime`, `manufacturing`, `dashboard-engine`, `ai-configurator` |
| 9 | `workflowruntime` | **IMPLEMENTED** (`P-0A` fixes `DEF-P5-01/02/03`) | `workflow_instances`, `workflow_tasks`, `workflow_parallel_branches`, `workflow_instance_history` | `WorkflowStartPort`, `WorkflowTaskActionPort`, `WorkflowOutcomeEvent` (`workflowruntime.api`) | `DashboardWidgetDataProvider` (P-3+) | Pub: `WorkflowOutcomeEvent`, `WorkflowTaskAssignedEvent`; Con: `SlaBreachedEvent` | `sharedkernel`, `workflowdefinition`, `organization`, `identity`, `dashboard-engine` (SPI only, P-3+) | `manufacturing`, `ai-configurator`, `document-intelligence`, `reporting-export` |
| 10 | `sla` | **IMPLEMENTED** | `sla_policies`, `sla_trackers` | `SlaController`, `SlaPolicyPort` | `DashboardWidgetDataProvider` (P-3+) | Pub: `SlaWarningEvent`, `SlaBreachedEvent`; Con: `WorkflowTaskAssignedEvent`, `WorkflowOutcomeEvent` | `sharedkernel`, `workflowruntime`, `dashboard-engine` (SPI only, P-3+) | `manufacturing`, `ai-configurator`, `document-intelligence` |
| 11 | `document-intelligence` | **PROPOSED (`P-2`)** | `uploaded_documents`, `document_extractions`, `document_chunks` | `DocumentExtractionPort` | None | Pub: `DocumentParsedEvent` | `sharedkernel` | `organization`, `workflowdefinition`, `workflowruntime`, `manufacturing`, `dashboard-engine` |
| 12 | `ai-configurator` | **PROPOSED (`P-2`)** | `ai_providers`, `ai_prompt_templates`, `ai_proposals`, `ai_proposal_versions`, `ai_usage_logs` | `AiProposalPort`, `DashboardConfigPublicationPort` (contract) | None | Pub: `ProposalGeneratedEvent`, `ProposalPublishedEvent`; Con: `DocumentParsedEvent` | `sharedkernel`, `document-intelligence`, generic publication ports | `dashboard-engine` concrete internals/repos, `workflowruntime`, `manufacturing` |
| 13 | `dashboard-engine` | **PARTIAL** (`dashboards` exists; SPI in `P-3`) | `dashboard_definitions`, `dashboard_widgets`, `widget_configurations` | `DashboardWidgetDataProvider` (SPI), `DashboardConfigPublicationPort` (impl), `DashboardQueryPort` | None | Pub: `DashboardLayoutPublishedEvent`; Con: `ProposalPublishedEvent` (via port) | `sharedkernel` | `manufacturing`, `workflowruntime`, `organization`, `sla`, `ai-configurator` |
| 14 | `reporting-export` | **PROPOSED (`P-5`)** | `report_definitions`, `report_export_jobs` | `ReportExportPort` | None | Pub: `ReportExportCompletedEvent` | `sharedkernel`, `dashboard-engine` (SPI/query) | `manufacturing`/`workflowruntime` internals, `ai-configurator` |
| 15 | `manufacturing` | **PROPOSED (`P-4`)** | `mfg_products`, `mfg_uoms`, `mfg_boms`, `mfg_sales_orders`, `mfg_inventory_ledger`, `mfg_stock_reservations`, `mfg_purchase_requisitions`, `mfg_work_orders`, `mfg_production_batches`, `mfg_qc_inspections`, `mfg_finished_goods_lots`, `mfg_dispatch_orders`, `mfg_order_sagas` | `ManufacturingOrderPort`, `ManufacturingOrderEvent` (`manufacturing.api`) | `DashboardWidgetDataProvider` (implemented in P-4 after P-3 SPI) | Pub: `ManufacturingOrderEvent`, `ProductionBatchCompletedEvent`, `QualityInspectionFailedEvent`; Con: `WorkflowOutcomeEvent` | `sharedkernel`, `organization`, `workflowruntime`, `dashboard-engine` (SPI only) | `dashboard-engine` internals, `ai-configurator`, `document-intelligence` |

> **Note on Existing Ancillary Modules:** Existing `attachments` and `billing` (`V6`/`V8`) remain active: `attachments` supports `workflowruntime` and `document-intelligence` file storage abstraction; `billing` remains strictly for **SaaS subscription & plan management** (`platform` boundary), completely separate from manufacturing customer invoicing or GL.

---

## 4. Architecture Diagrams (8 Views)

### 4.1 Logical System Architecture
```mermaid
flowchart TB
    Client["React 18 + TS SPA (Platform, Org Admin, Dept Mgr, Employee, Designer, Mfg)"]
    API["Spring Boot 3.3.5 Modular Monolith (RestController + SecurityFilterChain)"]
    Core["Platform Core: sharedkernel, platform, identity, organization, audit, notifications"]
    WF["Workflow & SLA: workflowdefinition, workflowruntime, sla, attachments"]
    AI["AI Configurator: document-intelligence, ai-configurator"]
    Biz["Operations: dashboard-engine (SPI), manufacturing (MVP + Saga), reporting-export"]
    DB[("PostgreSQL 16.14 (Primary Store + Outbox)")]
    Obj[("Object Storage Abstraction (S3 / Local)")]
    Mail["EmailProvider (Dev: SMTP | Prod: Brevo REST)"]

    Client --> API
    API --> Core
    API --> WF
    API --> AI
    API --> Biz
    Core --> DB
    WF --> DB
    AI --> DB
    AI --> Obj
    Biz --> DB
    Core --> Mail
```

### 4.2 Compile-Time Module Dependencies (Acyclic)
```mermaid
flowchart TD
    APP["app-bootstrap"] --> PLAT["platform"]
    APP --> ID["identity"]
    APP --> ORG["organization"]
    APP --> WFD["workflowdefinition"]
    APP --> WFR["workflowruntime"]
    APP --> SLA["sla"]
    APP --> DOC["document-intelligence"]
    APP --> AI["ai-configurator"]
    APP --> MFG["manufacturing"]
    APP --> DASH["dashboard-engine"]
    APP --> REP["reporting-export"]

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
    REP --> DASH
```

### 4.3 Runtime Event Communication (Transactional Outbox)
```mermaid
flowchart LR
    WFR["workflowruntime"] -- "Tx: write WorkflowOutcomeEvent" --> OB[("outbox_events")]
    MFG["manufacturing"] -- "Tx: write ManufacturingOrderEvent" --> OB
    OB -- "3-Phase Worker (Tx A -> Dispatch -> Tx B)" --> DEDUP["Consumer Dedup (tenant_id, event_id, consumer_name)"]
    DEDUP --> MFG_SAGA["ManufacturingOrderSaga"]
    DEDUP --> NOTIF["Notification / Email / SLA"]
    DEDUP --> AUD["Audit Trail"]
```

### 4.4 AI Publication Architecture (`CR-04`, `CR-10`)
```mermaid
flowchart LR
    Upload["SOP / Org Chart / Matrix"] --> DOC["document-intelligence (Extract & Chunk)"]
    DOC --> AI["ai-configurator (Immutable Proposal vN)"]
    AI --> Val["Deterministic Validator (rejects OS-DEC-09 reporting lines)"]
    Val --> Human["Org Admin Review & Explicit Approval"]
    Human --> Ports["Generic Publication Ports"]
    Ports --> ORG["OrganizationStructurePublicationPort"]
    Ports --> WFD["WorkflowDefinitionPublicationPort"]
    Ports --> DASH["DashboardConfigPublicationPort"]
```

### 4.5 Dashboard SPI (`CR-09`, `CR-13`)
```mermaid
flowchart TB
    DASH["dashboard-engine (Owns DashboardWidgetDataProvider SPI)"]
    APP["app-bootstrap (Injects List<DashboardWidgetDataProvider>)"]
    MFG_A["MfgWidgetAdapter (manufacturing, P-4)"]
    WFR_A["WorkflowWidgetAdapter (workflowruntime, P-3)"]
    ORG_A["OrgWidgetAdapter (organization, P-3)"]
    SLA_A["SlaWidgetAdapter (sla, P-3)"]

    MFG_A -. implements .-> DASH
    WFR_A -. implements .-> DASH
    ORG_A -. implements .-> DASH
    SLA_A -. implements .-> DASH
    APP --> DASH
    APP --> MFG_A
    APP --> WFR_A
    APP --> ORG_A
    APP --> SLA_A
```

### 4.6 Authentication & Authorization
```mermaid
flowchart LR
    Req["HTTP Request"] --> Filter["JwtAuthenticationFilter"]
    Filter --> PCheck{"Audience & Scope?"}
    PCheck -- "flownexus-platform + SCOPE_PLATFORM" --> Plat["/api/platform/** (Super Admin)"]
    PCheck -- "flownexus-tenant + SCOPE_TENANT" --> Ten["/api/** (TenantContext + Org Active + Email Verified)"]
    Ten --> Eval["AuthorizationScopeEvaluator (Exact-ID Scope Match, Deny-by-Default)"]
```

### 4.7 Deployment Architecture (Existing Render + Target Production)
```mermaid
flowchart LR
    User["Browser"] --> Web["flownexus-web (Nginx 1.27 Alpine, /api proxy)"]
    Web --> Api["flownexus-api (Spring Boot 3.3.5, Java 21, port 8080)"]
    Api --> PG[("PostgreSQL 16.14")]
    Api --> Brevo["Brevo REST API (prod) / SMTP (dev)"]
    Api -. "P-2 Future" .-> Obj[("S3-Compatible Object Storage")]
    Api -. "P-2 Future" .-> LLM["External AI Provider API"]
```

*(Diagram 8: Manufacturing Saga sequence is detailed in Document 3, Section 3.4.)*
