# FlowNexus — Phase 0: Project Discovery & Authoritative Requirements Baseline

**Date:** `2026-12-30`  
**Workspace:** `E:\Nexora v.1`  

## 1. Repository & Module Baseline
- **Backend (`apps/api`):** Java 21, Spring Boot 3.3.5 Modular Monolith with 16 domain/support modules:
  `aiconfigurator`, `attachments`, `audit`, `billing`, `dashboardengine`, `dashboards`, `documentintelligence`, `identity`, `manufacturing`, `notifications`, `organization`, `platform`, `reportingexport`, `sla`, `workflowdefinition`, `workflowruntime`, plus `sharedkernel`.
- **Frontend (`apps/web`):** React 18, TypeScript, Vite (`src/pages/` and `src/components/`).
- **Database & Migrations:** Flyway `V1`–`V26` (`V11`, `V15`, `V18`, `V22` PostgreSQL-specific under `classpath:db/postgresql`; remaining under `classpath:db/migration`). `spring.jpa.hibernate.ddl-auto: validate`.
- **Deployment (`render.yaml`, `infra/docker-compose.yml`):** Render Docker services (`flownexus-api`, `flownexus-web`) + PostgreSQL 16.

## 2. Authoritative Decisions Preserved
- **Platform & Auth (`PO-DEC-01`–`05`):** Separate `SCOPE_PLATFORM` vs `SCOPE_TENANT`, `Organization Code + User ID + Password` tenant login, email verification gate, Core Organization Configuration approval gate, Designation non-RBAC (`LLD-02 v1.5`).
- **Organization Structure (`OS-DEC-01`–`09`):** Optional Business Units, Branches, Locations; Department–Location M:N; exact-ID scope matching; transfer revokes non-org scoped grants; `OS-DEC-09` reporting hierarchy remains **DEFERRED**.
- **Workflow (`WF-DEC-01`–`04`, `AI-WF-DEC-01`, `CONF-01`):** Independent `WORKFLOW_DRAFT_CREATE` / `EDIT` / `VALIDATE` / `PUBLISH` permissions; `ANY_ONE` parallel approval/rejection; immutable published version deep-copy; mandatory human review before AI proposal publication.
- **Architecture & Manufacturing (`CR-01`–`CR-18`, `OUTBOX-01`, `SAGA-DEC-01`, `ARCH-DEC-01`–`03`):** `SharedKernel` purity; 3-phase Transactional Outbox with `FOR UPDATE SKIP LOCKED` + lease + DLQ + consumer deduplication; `DashboardWidgetDataProvider` SPI owned by `dashboardengine`; orchestrated `ManufacturingOrderSaga` with all 19 `CR-18` invariants.
- **Deferred Scope (`MFG-DEC-01`–`04`, `OS-DEC-09`):** Full MRP, IoT/PLC, Cost Accounting/GL, Supplier EDI, and Reporting Hierarchy remain explicitly deferred.
