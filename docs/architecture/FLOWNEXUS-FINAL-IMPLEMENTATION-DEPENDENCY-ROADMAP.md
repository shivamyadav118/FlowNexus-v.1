# FlowNexus — Final Implementation Dependency Roadmap

**Version:** `2.1`  
**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL`  
**Flyway Baseline:** `V1`–`V19` Historical Baseline; `V20` (`P-0B`) & `V21`/`V22` (`P-1`) Applied on PostgreSQL 16.14  
**Fixes:** `CR-11`, `CR-13` (`DashboardWidgetDataProvider` SPI in `P-3` before `manufacturing` adapter in `P-4`), `CR-17`  
**Date:** `2026-12-30`

---

## 1. Authoritative Dependency Graph (`CR-13`, `CR-17`)

```mermaid
flowchart LR
    P0A["P-0A: COMPLETED"] --> P0B["P-0B: COMPLETED (V20)"]
    P0B --> P1["P-1: LLD-03 Org Structure (V21-V22)"]
    P0B --> P2["P-2: AI Configurator (AFTER REQUIRED DECISIONS)"]
    P1 --> P3["P-3: Dashboard SPI & Designer UI (AFTER DEPENDENCIES)"]
    P1 --> P4["P-4: Manufacturing MVP (AFTER DASHBOARD SPI)"]
    P2 --> P3
    P3 --> P4
    P3 --> P5["P-5: Reporting & Export (FINAL REPORTING PHASE)"]
    P4 --> P5
```

> **CR-13 Ordering Guarantee:** `P-3` delivers `DashboardWidgetDataProvider` SPI before `P-4` (`manufacturing`) implements its `MfgWidgetAdapter`. No phase consumes an API or SPI scheduled for a later phase.

---

## 2. Phase-by-Phase Execution Status & Plan (`CR-17`)

### Phase `P-0A` — Workflow Runtime Defect Remediation (`CR-11`) — **`COMPLETED`**
- **Scope:** `DEF-P5-01` (`enterPhase` & `resubmit` SLA start), `DEF-P5-02` (`rejectTask` auth vs `IN_PROGRESS` guard), `DEF-P5-03` (`amount >> 1000` regex fix).
- **Database Migrations:** None (`V1`–`V19` untouched).
- **Verification:** `PASS` (H2 + PostgreSQL 16.14 + `ModuleBoundaryTest`, zero failures/skips).

### Phase `P-0B` — Transactional Outbox Hardening & `sharedkernel` Cleanup — **`COMPLETED`**
- **Scope:** 3-phase Outbox (`Tx A` `FOR UPDATE SKIP LOCKED` -> `OutboxDispatcher` zero DB Tx -> `Tx B` ack/jittered retry/`DEAD_LETTER`), `outbox_consumer_dedup`, expired-lease sweeper, DLQ replay endpoints, `sharedkernel` `CR-08` contracts (`DomainEntityRef`, `OutboxEnvelope`, `OutboxEventHandler`), and strengthened `ModuleBoundaryTest`.
- **Database Migrations:** `V20__outbox_hardening_and_dedup.sql` (applied & verified on H2 and PostgreSQL 16.14).
- **Governance:** `ARCH-DEC-01` & `ARCH-DEC-02` (`IMPLEMENTED — PRODUCT OWNER RATIFICATION PENDING`).

### Phase `P-1` — `LLD-03` Organization Structure Management — **`NEXT` (Implemented & Verified on Branch)**
- **Scope:** `BusinessUnit`, `Branch`, `Location`, `DepartmentLocation` M:N, `Department.businessUnitId`, `Team.locationId`, atomic 10-step `EmployeeLifecycleService.transfer` with `OS-DEC-06` non-`ORGANIZATION` scope revocation, `OrgAdminDashboard` UI. (`OS-DEC-09` reporting hierarchy remains deferred.)
- **Database Migrations:** `V21__organization_structure.sql` + `V22__organization_structure_pg_constraints.sql` (verified on H2 & PostgreSQL 16.14).

### Phase `P-2` — Document Intelligence & AI Configurator — **`AFTER REQUIRED DECISIONS`**
- **Prerequisites:** `P-0B` complete; `AI-WF-DEC-01`, `CONF-01`, `INFRA-DEC-01`, `ARCH-DEC-04` approved by PO.
- **Modules Affected:** `document-intelligence`, `ai-configurator`, `organization`, `workflowdefinition`, `audit`, `apps/web`.
- **Exclusions:** No direct AI mutation of active config; no `dashboard-engine` internal coupling (`DashboardConfigPublicationPort` contract only).
- **Database Migrations:** `V23`+ (planned if schema changes are needed).
- **Exit Criteria:** Upload -> immutable proposal -> mandatory human review & approval -> publication passes with audit trail.

### Phase `P-3` — Dashboard Engine SPI & Visual Workflow Designer UI — **`AFTER DEPENDENCIES`**
- **Prerequisites:** `P-1` and `P-2` complete; `ARCH-DEC-03` confirmed; `INFRA-DEC-02` (for caching optimization).
- **Modules Affected:** `dashboard-engine`, `organization`, `workflowruntime`, `sla`, `app-bootstrap`, `apps/web`.
- **Exclusions:** No `manufacturing` adapter yet (delivered in `P-4`).
- **Database Migrations:** `V24`+ (planned if schema changes are needed).
- **Exit Criteria:** `DashboardWidgetDataProvider` SPI live with zero concrete business module dependencies; Workflow Designer UI verified.

### Phase `P-4` — Manufacturing MVP & `ManufacturingOrderSaga` — **`AFTER DASHBOARD SPI`**
- **Prerequisites:** `P-1` complete AND **`P-3` (`DashboardWidgetDataProvider` SPI) complete (`CR-13`)**; `SAGA-DEC-01` confirmed.
- **Modules Affected:** `manufacturing`, `workflowruntime`, `organization`, `dashboard-engine` (SPI only), `notifications`, `audit`, `apps/web`.
- **Exclusions:** Full MRP (`MFG-DEC-01`), IoT/PLC (`MFG-DEC-02`), Cost Accounting/GL (`MFG-DEC-03`), Supplier EDI (`MFG-DEC-04`).
- **Database Migrations:** `V25`+ (planned if schema changes are needed).
- **Exit Criteria:** All 19 `CR-18` invariant tests, PG16 stock reservation concurrency, Saga A–K recovery, and 10,000 Fans E2E pass.

### Phase `P-5` — Reporting, Export & Enterprise Hardening — **`COMPLETED (V26)`**
- **Prerequisites:** `P-3` and `P-4` complete.
- **Modules Affected:** `reportingexport`, `dashboardengine`, `audit`, `apps/web`.
- **Database Migrations:** `V26__reporting_export_foundation.sql` (applied & verified on H2 and PostgreSQL 16.14).
- **Exit Criteria:** Multi-format CSV/XLSX/PDF export, async lease-protected export jobs, tenant/scope authorization, ArchUnit (9/9), full H2 regression (118/118), PG16 concurrency test, and `apps/web` build all **PASS**.
