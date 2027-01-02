# 06 — Database & Domain Model Analysis

## 1. Existing Domain Relationship Diagram (Core + Extensions)
```mermaid
erDiagram
    ORGANIZATIONS ||--o{ TENANT_USERS : has
    ORGANIZATIONS ||--o{ BUSINESS_UNITS : configures
    ORGANIZATIONS ||--o{ DEPARTMENTS : configures
    DEPARTMENTS ||--o{ TEAMS : contains
    TENANT_USERS ||--o{ TENANT_USER_ROLES : assigned
    TENANT_USER_ROLES ||--o{ TENANT_USER_ROLE_SCOPES : scoped_by
    WORKFLOW_DEFINITIONS ||--o{ WORKFLOW_VERSIONS : versions
    WORKFLOW_VERSIONS ||--o{ WORKFLOW_PHASES : stages
    WORKFLOW_INSTANCES ||--o{ WORKFLOW_TASKS : executes
    MFG_PRODUCTS ||--o{ MFG_BOMS : composed_of
    MFG_SALES_ORDERS ||--|| MFG_ORDER_SAGAS : orchestrates
    MFG_ORDER_SAGAS ||--o{ MFG_WORK_ORDERS : schedules
    MFG_WORK_ORDERS ||--o{ MFG_PRODUCTION_BATCHES : produces
    MFG_PRODUCTION_BATCHES ||--o{ MFG_QC_INSPECTIONS : inspects
    MFG_QC_INSPECTIONS ||--o{ MFG_FINISHED_GOODS_LOTS : certifies
    REPORT_DEFINITIONS ||--o{ REPORT_EXPORT_JOBS : generates
```

## 2. Flyway Migration Baseline (`V1`–`V27`)
- **`V1`–`V19`:** Core multi-tenancy, RBAC, email verification, designation management, workflow designer.
- **`V20`:** Outbox hardening (`locked_by`, `lease_expires_at`, `outbox_consumer_dedup`).
- **`V21`–`V22`:** Organization structure (`business_units`, `branches`, `locations`, `department_locations`, `membership_history`).
- **`V23`:** Document intelligence & AI configurator (`uploaded_documents`, `ai_proposals`, `ai_proposal_versions`).
- **`V24`:** Dashboard engine (`dashboard_definitions`, `dashboard_widgets`).
- **`V25`:** Manufacturing MVP & Saga (15 `mfg_*` tables).
- **`V26`:** Reporting & export (`report_definitions`, `report_export_jobs`, `report_execution_logs`, `report_schedules`).
- **`V27`:** Sequential User ID (`tenant_user_code_seq` -> `TNT01`, `TNT02`, ...).

## 3. Proposed Extended Domain Model (Future Additive Migrations `V28+`)
- `departments.parent_department_id` (sub-departments)
- `employee_reporting_lines` (`OS-DEC-09` pending Product Owner approval)
- `business_operations_registry` (Capability Registry metadata)
- `mfg_suppliers`, `mfg_work_centers`, `mfg_cost_sheets` (extended manufacturing costing & machine allocation)
