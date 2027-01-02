# 07 — Existing API Analysis

## Backend REST Controllers (23 Module Controllers + HealthController)

| Controller | Base Path | Scope |
|---|---|---|
| `HealthController` | `/actuator/health` | Public DB probe (`SELECT 1`) |
| `AuthController`, `EmailVerificationController`, `RbacController` | `/api/auth/**`, `/api/v1/auth/**`, `/api/rbac/**` | Auth, verification, RBAC |
| `PlatformController`, `SupportAccessController`, `BillingController` | `/api/platform/**`, `/api/billing/**` | `SCOPE_PLATFORM` |
| `OrganizationController`, `StructureCatalogController`, `EmployeeController`, `DesignationController` | `/api/org/**`, `/api/v1/org-structure/**`, `/api/employees/**`, `/api/designations/**` | `SCOPE_TENANT` |
| `WorkflowDefinitionController`, `WorkflowRuntimeController`, `QueueController`, `SlaController`, `AttachmentController` | `/api/workflows/**`, `/api/queues/**`, `/api/sla/**`, `/api/attachments/**` | `SCOPE_TENANT` |
| `DocumentIntelligenceController`, `AiConfiguratorController` | `/api/v1/documents/**`, `/api/v1/ai-config/**` | `SCOPE_TENANT` |
| `DashboardController`, `DashboardEngineController` | `/api/dashboards/**`, `/api/v1/dashboards/**` | `SCOPE_TENANT` |
| `ManufacturingController` | `/api/v1/manufacturing/**` | `SCOPE_TENANT` |
| `ReportingController` | `/api/v1/reports/**`, `/api/v1/platform/reports/**` | `SCOPE_TENANT` / `SCOPE_PLATFORM` |
| `NotificationController`, `AuditController` | `/api/notifications/**`, `/api/audit/**` | `SCOPE_TENANT` / `SCOPE_PLATFORM` |

## API Interaction Sequence (Idempotent Command + Async Outbox)
```mermaid
sequenceDiagram
    participant UI as React SPA
    participant API as Spring Controller
    participant Svc as Application Service
    participant DB as PostgreSQL 16
    UI->>API: POST /api/v1/... (Authorization + Idempotency-Key)
    API->>Svc: Validate DTO + TenantContext
    Svc->>DB: Local ACID Tx (Domain + outbox_events)
    DB-->>Svc: Commit
    API-->>UI: 201/202 DTO (zero JPA entities exposed)
```
