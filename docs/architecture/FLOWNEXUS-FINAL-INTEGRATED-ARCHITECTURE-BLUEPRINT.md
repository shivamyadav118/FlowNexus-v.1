# FlowNexus — Final Integrated Architecture Blueprint

**Version:** `2.1`  
**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL`  
**Scope:** Complete Product, Security, Database, Frontend, NFR & Testing Blueprint  
**Date:** `2026-12-30`

---

## 1. Four Major Product Areas (Industry-Independent, Manufacturing-First)

1. **Platform Administration (`/platform-login`, `/platform/dashboard`):**
   - Separate `SCOPE_PLATFORM` (`flownexus-platform` JWT audience, `fn_platform_refresh` cookie).
   - Organization provisioning, activation/suspension, subscription & plans (`billing`), platform users, support access sessions, platform audit, system health, and (`P-2`) AI provider/model/usage/cost analytics.
2. **Organization Administration (`/dashboard/org-admin`):**
   - `OrganizationSettings` (`designation_enabled` defaults to `false`), Core Organization Configuration 5-item approval gate, Departments, Teams, Designations, Employees & Invitations, Custom RBAC Roles/Permissions/Scopes, Workflow Configuration, Approvals, Analytics, and (`P-1`) Business Units, Branches, Locations.
3. **Employee Application (`/dashboard/employee`, `/dashboard/dept-manager`):**
   - My Overview, My Tasks, Start Workflow, My Drafts, Submitted Requests/Approvals, Notifications, My Profile (+ `P-3` Calendar & Team Collaboration).
   - **Unified Workflow Rule:** Leave, purchase, complaints, resignation, asset requests, and material requisitions ALL execute on the single generic `workflowdefinition` + `workflowruntime` engine — never separate hardcoded workflow engines.
4. **AI-Configured Organization (`P-2`):**
   - Analyzes Org Charts, SOPs, Approval Matrices, HR Policies, Manufacturing & Operational docs.
   - Lifecycle: `Document Ingestion -> Extraction -> Proposal -> Versioning -> Deterministic Validation -> Human Review -> Approval -> Publication -> Audit`. AI never mutates active production configuration directly.

---

## 2. Security, Identity & RBAC Architecture

- **Strict Context Separation:** `SecurityConfig` isolates `/api/platform/**` (`SCOPE_PLATFORM`) from `/api/**` (`SCOPE_TENANT`). `JwtTokenService` enforces distinct audiences (`flownexus-platform` vs. `flownexus-tenant`) and key rotation (`kid`).
- **Tenant Isolation:** `JwtAuthenticationFilter` validates non-revoked `jti`, active account/user, `emailVerified = true`, active organization, and `tokenVersion`, populating `TenantContext`.
- **Hybrid RBAC & Exact-ID Scope Matching:** `AuthorizationScopeEvaluator` (`identity`) implements `AuthorizationEvaluator` (`sharedkernel`). Supports system + tenant-defined custom roles, permission-based + resource-level authorization, exact-ID `ScopeType` (`ORGANIZATION`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `DEPARTMENT`, `TEAM`, `RESOURCE`, `ASSIGNED_ONLY`, `REQUESTER_OWNED`), and **deny-by-default**.
- **Department Membership Rule:** Department membership alone NEVER grants permissions; roles are never hardcoded to department IDs; frontend visibility never replaces backend enforcement.
- **Lifecycle:** Invitation -> email verification -> password setup -> deactivation -> verified reactivation -> (`P-1`) transfer revoking old non-org scoped grants (`OS-DEC-06`). Background workers set/clear `TenantContext` per outbox row.

---

## 3. Database Architecture & Core ER Diagram (PostgreSQL 16.14 Baseline)

- **Existing Applied Baseline (`V1`–`V22`):** `V1`–`V10`, `V12`–`V14`, `V16`–`V17`, `V19`, `V20` (`P-0B` Outbox + Dedup), `V21` (`P-1` LLD-03 Org Structure) in `classpath:db/migration`, plus PostgreSQL-specific `V11`, `V15`, `V18`, `V22` (`P-1` PG constraints) in `classpath:db/postgresql`. Never rewrite applied migrations.
- **Planned Future Migrations (If Schema Changes Are Needed):** `V23` (`P-2` Document Intelligence & AI Configurator), `V24` (`P-3` Dashboard Engine), `V25` (`P-4` Manufacturing MVP & Saga), `V26` (`P-5` Reporting & Export).
- **MongoDB Evaluation (`INFRA-DEC-01`):** **NOT required.** PostgreSQL 16.14 `JSONB` + `tsvector` + S3-compatible object storage handles parsed document metadata, chunks, AI proposals, and dynamic dashboard/form schemas without introducing a second operational database engine.

```mermaid
erDiagram
    ORGANIZATIONS ||--o{ TENANT_USERS : has
    ORGANIZATIONS ||--|| ORGANIZATION_SETTINGS : configures
    ORGANIZATIONS ||--o{ DEPARTMENTS : owns
    DEPARTMENTS ||--o{ TEAMS : contains
    ORGANIZATIONS ||--o{ DESIGNATIONS : defines
    TENANT_USERS ||--o{ EMPLOYEE_DESIGNATION_HISTORY : tracks
    ORGANIZATIONS ||--o{ WORKFLOW_DEFINITIONS : defines
    WORKFLOW_DEFINITIONS ||--o{ WORKFLOW_INSTANCES : executes
    WORKFLOW_INSTANCES ||--o{ WORKFLOW_TASKS : spawns
    WORKFLOW_TASKS ||--o{ SLA_TRACKERS : monitors
    ORGANIZATIONS ||--o{ OUTBOX_EVENTS : emits
    ORGANIZATIONS ||--o{ MFG_SALES_ORDERS : receives
    MFG_SALES_ORDERS ||--|| MFG_ORDER_SAGAS : orchestrates
    MFG_SALES_ORDERS ||--o{ MFG_WORK_ORDERS : schedules
    MFG_WORK_ORDERS ||--o{ MFG_PRODUCTION_BATCHES : produces
    MFG_PRODUCTION_BATCHES ||--o{ MFG_QC_INSPECTIONS : verifies
    MFG_QC_INSPECTIONS ||--o{ MFG_FINISHED_GOODS_LOTS : certifies
```

---

## 4. Frontend Architecture (`apps/web`: React 18.3.1 + TypeScript 5.6 + Vite)

- **Implemented Screens:** `LoginPage`, `PlatformLoginPage`, `ActivateOrganizationPage`, `AcceptInvitationPage`, `VerifyEmailPage`, `SuperAdminDashboard`, `OrgAdminDashboard`, `DeptManagerDashboard` (note: `workflows` and `sla` tabs currently placeholder), `EmployeeDashboard`.
- **Proposed Screens:** Visual Workflow Designer (`P-3`), Business Unit / Branch / Location & Transfer UI (`P-1`), AI Document Upload & Proposal Review (`P-2`), Manufacturing Operations & Saga Tracker (`P-4`), Dynamic Dashboard Builder (`P-3`), Reporting Export (`P-5`).
- **Rules:** Capability- and configuration-driven navigation; in-memory access token + HttpOnly refresh cookie; loading, empty, and error states; backend authorization remains authoritative.

---

## 5. Deployment, NFR & Complete Testing Strategy

- **Existing Deployment (`render.yaml`):** `flownexus-api` (Java 21 Docker, `SPRING_PROFILES_ACTIVE=prod`, Brevo REST API) + `flownexus-web` (Nginx 1.27 Alpine reverse proxy via `nginx.conf.template`) + Render PostgreSQL. Local dev uses `infra/docker-compose.yml` (`postgres:16-alpine`) and `SmtpEmailProvider` (`dev` profile).
- **Testing Matrix:**
  - **Requires Real PostgreSQL 16.14 (Never H2-Only):** Exclusion constraints (`ex_edh_no_overlap`), `FOR UPDATE` / `FOR UPDATE SKIP LOCKED` concurrency tests (`PostgresPhase5AnyOneConcurrencyTest`, `PostgresPhaseBConcurrencyAndConstraintsTest`, `PostgresConcurrentTaskClaimTest`, `PostgresPhaseCConcurrencyTest`), Flyway migration tests (`V12`–`V19`), Outbox lease recovery, and atomic inventory reservations.
  - **H2 + Unit + ArchUnit:** `ModuleBoundaryTest`, service/condition validator unit tests, RBAC/tenant isolation MockMvc tests.
  - **Frontend & System:** Component/route auth tests, Chrome E2E, load tests, and PG backup/restore verification.

---

## 6. Authoritative 12-Document Suite

1. [FLOWNEXUS-COMPLETE-ARCHITECTURE-MASTER-GUIDE.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-COMPLETE-ARCHITECTURE-MASTER-GUIDE.md) *(Authoritative Entry Point)*
2. [FLOWNEXUS-FINAL-INTEGRATED-ARCHITECTURE-BLUEPRINT.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-FINAL-INTEGRATED-ARCHITECTURE-BLUEPRINT.md)
3. [FLOWNEXUS-FINAL-MODULE-ARCHITECTURE.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-FINAL-MODULE-ARCHITECTURE.md)
4. [FLOWNEXUS-END-TO-END-INTEGRATION-DESIGN.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-END-TO-END-INTEGRATION-DESIGN.md)
5. [FLOWNEXUS-SYSTEM-INTEGRATION-CONTRACTS.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-SYSTEM-INTEGRATION-CONTRACTS.md)
6. [FLOWNEXUS-FINAL-IMPLEMENTATION-DEPENDENCY-ROADMAP.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-FINAL-IMPLEMENTATION-DEPENDENCY-ROADMAP.md)
7. [FLOWNEXUS-ARCHITECTURE-DECISION-REGISTER.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-ARCHITECTURE-DECISION-REGISTER.md)
8. [FLOWNEXUS-ARCHITECTURE-REVIEW-AND-CORRECTION-REPORT.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-ARCHITECTURE-REVIEW-AND-CORRECTION-REPORT.md)
9. [FLOWNEXUS-FINAL-ARCHITECTURE-CONSISTENCY-AND-ACCEPTANCE-REPORT.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-FINAL-ARCHITECTURE-CONSISTENCY-AND-ACCEPTANCE-REPORT.md)
10. [FLOWNEXUS-PRODUCT-OWNER-DECISION-SHEET.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-PRODUCT-OWNER-DECISION-SHEET.md)
11. [FLOWNEXUS-IMPLEMENTATION-READINESS-AND-BASELINE-ASSESSMENT.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-IMPLEMENTATION-READINESS-AND-BASELINE-ASSESSMENT.md)
12. [FLOWNEXUS-ARCHITECTURE-TRACEABILITY-MATRIX.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-ARCHITECTURE-TRACEABILITY-MATRIX.md)
