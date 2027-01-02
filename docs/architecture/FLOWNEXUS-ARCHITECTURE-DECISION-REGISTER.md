# FlowNexus — Architecture Decision Register

**Version:** `2.1`  
**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL`  
**Date:** `2026-12-30`  
**Governance Rule:** No approved decision is modified. No pending decision is marked approved without explicit Product Owner sign-off.

---

## 1. Approved Product Owner Decisions (Preserved Unchanged)

- **`PO-DEC-01` through `PO-DEC-05` (`APPROVED`):** Tenant login via Organization Code + User ID + Password with User ID normalization; mandatory email verification; Core Organization Configuration approval required before employee invitations; Org Admin self-approval permitted with audit.
- **`OS-DEC-01` through `OS-DEC-09` (`APPROVED`):** Configurable optional Business Units/Branches/Locations; Departments under Org or BU; Dept–Location M:N; Location under Org or Branch; primary membership initially; transfer revokes old non-org scoped grants (`OS-DEC-06`); archived units preserve history (`OS-DEC-07`); exact-ID scope matching & fail-closed authorization (`OS-DEC-08`); **`OS-DEC-09` reporting hierarchy remains DEFERRED**.
- **`WF-DEC-01` through `WF-DEC-03` (`APPROVED`):** Option A workflow draft creation authority (`WORKFLOW_DRAFT_CREATE`); `ANY_ONE` parallel approval/rejection with atomic sibling cancellation; published version deep-copy & UUID reference remapping; separate CREATE/EDIT/VALIDATE/PUBLISH/ARCHIVE permissions.
- **`LLD-02 v1.5` (`APPROVED`):** Designation optional & independent of Role/Employee Category; `designationId` nullable; **`designation_enabled` defaults to `false`** (`V17` verified, `CR-14`); disabled writes return `409 Conflict`, reads remain supported; `ACTIVE -> ARCHIVED` terminal; explicit NULL history record on clear; global lock order (`OrganizationSettings -> Designation -> Invitation -> TenantUser`).
- **`LLD-04` (`APPROVED`):** Workflow Designer & Publisher specification preserved intact.

---

## 2. Pending Product Owner Decisions (`PENDING PRODUCT OWNER APPROVAL`)

*(Full options, trade-offs, and recommendations are consolidated in [FLOWNEXUS-PRODUCT-OWNER-DECISION-SHEET.md](file:///E:/Nexora%20v.1/docs/architecture/FLOWNEXUS-PRODUCT-OWNER-DECISION-SHEET.md).)*

| ID | Topic | Status | Blocks |
|---|---|---|---|
| **`WF-DEC-04`** | Parallel Rejection Sibling `AUTO_CANCELLED_REJECTION` History (`LLD-04` Preserved) | `PENDING PRODUCT OWNER APPROVAL` | Non-blocking (audit symmetry only) |
| **`AI-WF-DEC-01`** | AI-Assisted Workflow Generation Policy (Mandatory Human Review & Publication Auth) | `PENDING PRODUCT OWNER APPROVAL` | Gates `P-2` AI workflow publication (**NON-BLOCKING for `P-0A`/`P-0B`/`P-1`**) |
| **`CONF-01`** | AI Configuration Confidence & Mandatory Human Approval (All AI Org/Config Proposals) | `PENDING PRODUCT OWNER APPROVAL` | Gates `P-2` (`ai-configurator`) |
| **`INFRA-DEC-01`** | Object Storage & MongoDB Evaluation (PostgreSQL 16 + S3 vs MongoDB) | `PENDING PRODUCT OWNER APPROVAL` | `P-2` |
| **`INFRA-DEC-02`** | Redis Cache & Rate-Limiting Store | `PENDING PRODUCT OWNER APPROVAL` | `P-3` caching |
| **`MFG-DEC-01`** | Automated MRP Explosion & Multi-Warehouse Bin Optimization | `PENDING PRODUCT OWNER APPROVAL` | Post-`P-4` MVP |
| **`MFG-DEC-02`** | Shop-Floor IoT / PLC Telemetry & OEE | `PENDING PRODUCT OWNER APPROVAL` | Post-`P-4` MVP |
| **`MFG-DEC-03`** | Lot-Level Cost Accounting & Financial GL Sync | `PENDING PRODUCT OWNER APPROVAL` | Post-`P-4` MVP |
| **`MFG-DEC-04`** | External Supplier EDI / Vendor Portal | `PENDING PRODUCT OWNER APPROVAL` | Post-`P-4` MVP |

---

## 3. Architecture Recommendations (`NEW RECOMMENDATION` — Awaiting PO Sign-Off)

| ID | Recommendation | Status | Blocks |
|---|---|---|---|
| **`ARCH-DEC-01`** | Modular Monolith + 3-Phase Transactional Outbox (`CR-08`, `CR-16`) | `IMPLEMENTED — PRODUCT OWNER RATIFICATION PENDING` | `P-0B` complete & PASS |
| **`ARCH-DEC-02`** | Acyclic Compile-Time Boundaries via ArchUnit (`CR-02`, `CR-07`) | `IMPLEMENTED — PRODUCT OWNER RATIFICATION PENDING` | `P-0B` complete & PASS |
| **`ARCH-DEC-03`** | `DashboardWidgetDataProvider` SPI owned by `dashboard-engine` (`CR-09`, `CR-13`) | `NEW RECOMMENDATION` | `P-3` & `P-4` |
| **`ARCH-DEC-04`** | Generic AI Publication Ports (`CR-10`) | `NEW RECOMMENDATION` | `P-2` |
| **`SAGA-DEC-01`** | Orchestrated `ManufacturingOrderSaga` in `manufacturing` (`CR-01`, `CR-12`) | `NEW RECOMMENDATION` | `P-4` |
