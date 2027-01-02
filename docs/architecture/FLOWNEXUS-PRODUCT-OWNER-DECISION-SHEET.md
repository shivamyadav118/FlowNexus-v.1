# FlowNexus — Consolidated Product Owner Decision Sheet

**Version:** `1.1`  
**Status:** `PENDING PRODUCT OWNER APPROVAL`  
**Date:** `2026-12-30`  
**Purpose:** Single consolidated decision sheet for Product Owner review, ratification, and sign-off.

---

## 1. Pending Product & Infrastructure Decisions

### `WF-DEC-04` — Parallel Rejection Sibling Cancellation History (`LLD-04` Preserved)
1. **Exact Decision Question:** When a parallel stage (`ALL` or `ANY_ONE`) is rejected and sibling open tasks are cancelled (`TaskStatus.CANCELLED`), should `WorkflowRuntimeService.rejectTask()` also emit a per-task `AUTO_CANCELLED_REJECTION` history row in `workflow_instance_history` (matching `ANY_ONE` approval's `AUTO_CANCELLED_ANY_ONE` audit symmetry)?
2. **Available Options:**
   - *Option A:* Emit per-task `AUTO_CANCELLED_REJECTION` history rows for every cancelled sibling task on parallel rejection.
   - *Option B:* Keep only the single `REJECTED` history row on the rejecting task/instance.
3. **Technical Impact:** Option A adds a small history insert loop in `WorkflowRuntimeService.rejectTask()` alongside existing sibling cancellation; Option B requires zero code change.
4. **Business Impact:** Option A provides full task-level audit symmetry in workflow history timelines.
5. **Recommended Option:** **Option A (Emit per-task `AUTO_CANCELLED_REJECTION` history rows)**.
6. **Reason:** Eliminates audit-trail asymmetry between `ANY_ONE` approval cancellation (`AUTO_CANCELLED_ANY_ONE`) and parallel rejection (`RISK-10`).
7. **Implementation Consequences:** Additive change in `workflowruntime` (`rejectTask`); zero schema changes.
8. **Blocks Any Phase?** **NO** (non-blocking for `P-0A`, `P-0B`, `P-1`, and `P-2`).

### `AI-WF-DEC-01` — AI-Assisted Workflow Generation Policy (Scope: AI-Generated Workflows)
1. **Exact Decision Question:** Should AI-generated workflow definitions, stages, conditions, and approval rules (`ai-configurator`) be permitted to auto-publish or auto-bind active tenant roles/departments, or must they remain draft proposals requiring mandatory human review and explicit publication authorization?
2. **Available Options:**
   - *Option A:* AI generates immutable workflow draft proposals with suggested role/department mappings; an authorized tenant user (`WORKFLOW_DRAFT_CREATE` / `WORKFLOW_PUBLISH` / Org Admin) must explicitly review, validate via `WorkflowGraphValidator`, and authorize publication.
   - *Option B:* AI auto-publishes generated workflows above a confidence threshold.
3. **Technical Impact:** Option A routes all AI-generated workflows through `WorkflowDefinitionPublicationPort`, `WorkflowGraphValidator`, and existing `LLD-04` permission checks (`WORKFLOW_VALIDATE`, `WORKFLOW_PUBLISH`).
4. **Business Impact:** Prevents unverified or hallucinated approval routing from entering active production.
5. **Recommended Option:** **Option A (Mandatory Human Review & Explicit Publication Authorization)**.
6. **Reason:** Preserves `LLD-04` workflow governance and complements `CONF-01` for workflow artifacts.
7. **Implementation Consequences:** `ai-configurator` outputs `WorkflowDefinition` drafts in `DRAFT` status only; never mutates `PUBLISHED` workflows directly.
8. **Blocks Any Phase?** **NO for `P-0A`, `P-0B`, `P-1`**. Gates **`P-2`** AI workflow generation/publication.

### `CONF-01` — AI Configuration Confidence & Mandatory Human Approval (Scope: All AI Organization & Configuration Proposals)
1. **Exact Decision Question:** For all AI-generated organization and configuration proposals (organizational structures, Business Units/Branches/Locations/Departments/Teams, roles, permissions, dashboards, and general tenant configuration), can any proposal auto-publish above a confidence threshold?
2. **Available Options:**
   - *Option A:* Zero auto-publication; 100% of AI-generated configuration proposals require mandatory human review and explicit publication authorization regardless of confidence score (`CR-04`).
   - *Option B:* Auto-publish proposals when confidence >= 0.95.
3. **Technical Impact:** Option A enforces immutable `ProposalVersion` snapshots, approval invalidation on edit, deterministic validation (including rejecting `OS-DEC-09` reporting-line candidates), and explicit publication authorization.
4. **Business Impact:** Guarantees tenant administrators retain full authority over organizational structure, RBAC, and dashboards.
5. **Recommended Option:** **Option A (Mandatory Human Review & Explicit Publication Authorization)**.
6. **Reason:** Enterprise multi-tenant safety, compliance, and alignment with `AI-WF-DEC-01`.
7. **Implementation Consequences:** Confidence scores are surfaced as review indicators only; publication ports reject unapproved proposals.
8. **Blocks Any Phase?** Gates **`P-2`** (`ai-configurator`).

### `INFRA-DEC-01` — Document Storage & MongoDB Evaluation
1. **Exact Decision Question:** Should `document-intelligence` and `ai-configurator` introduce MongoDB alongside PostgreSQL 16.14, or use PostgreSQL 16.14 (`JSONB` + `tsvector`) + S3-compatible Object Storage?
2. **Available Options:**
   - *Option A:* PostgreSQL 16.14 (`JSONB` + `tsvector`) + S3-compatible Object Storage (no MongoDB).
   - *Option B:* Add MongoDB as a secondary operational database.
3. **Technical & Business Impact:** Option A avoids dual-DB backup/consistency/Render hosting complexity while supporting structured JSONB/search and large binary files in object storage.
4. **Recommended Option:** **Option A (PostgreSQL 16.14 + S3 Object Storage; No MongoDB)**.
5. **Reason:** PostgreSQL 16 `JSONB` covers semi-structured extractions/proposals without adding a second DB cluster.
6. **Implementation Consequences:** `document-intelligence` uses an `ObjectStoragePort` abstraction (local FS in `dev`, S3 in `prod`).
7. **Blocks Any Phase?** Gates **`P-2`** persistence schema (`V23`+).

### `INFRA-DEC-02` — Redis Cache & Rate-Limiting Store
1. **Exact Decision Question:** Should `P-3` introduce Redis for tenant-keyed dashboard caching and API rate limiting, or use Caffeine in-memory / PostgreSQL initially?
2. **Available Options:**
   - *Option A:* Caffeine in-memory / PG rate-limit initially; Redis optional when multi-instance scaling is enabled.
   - *Option B:* Provision managed Redis immediately in `P-3`.
3. **Technical & Business Impact:** Option A keeps Render deployment lean (`flownexus-api` + `flownexus-web` + PG) with a `CachePort` abstraction and zero extra infra cost.
4. **Recommended Option:** **Option A (Caffeine/Adapter now, Redis optional for multi-node prod)**.
5. **Reason:** Avoids premature infrastructure complexity.
6. **Implementation Consequences:** `dashboard-engine` uses Spring Cache abstraction keyed by `(tenantId, widgetId, filterHash)`.
7. **Blocks Any Phase?** Gates **`P-3`** caching optimization only (not core `P-3` SPI).

### `MFG-DEC-01` — Automated MRP Explosion & Multi-Warehouse Bin Optimization
1. **Exact Decision Question:** Include automated multi-level MRP & bin routing in `P-4` MVP or defer post-MVP?
2. **Available Options:** *Option A:* Defer post-`P-4` MVP. *Option B:* Include in `P-4`.
3. **Technical & Business Impact:** Deferring keeps `P-4` focused on core 10,000-fan order execution without delaying delivery.
4. **Recommended Option:** **Option A (Defer post-`P-4` MVP)**.
5. **Reason:** Keeps `P-4` deliverable and focused.
6. **Implementation Consequences:** `P-4` implements single/basic BOM shortage PR + warehouse/bin boundary fields.
7. **Blocks Any Phase?** **No** (post-`P-4` only).

### `MFG-DEC-02` — Shop-Floor IoT / PLC Telemetry & Machine OEE
1. **Exact Decision Question:** Include live PLC/IoT machine telemetry in `P-4` MVP or defer post-MVP?
2. **Available Options:** *Option A:* Defer post-`P-4`. *Option B:* Include in `P-4`.
3. **Technical & Business Impact:** Hardware integration requires edge gateways unrelated to core SaaS workflow orchestration.
4. **Recommended Option:** **Option A (Defer post-`P-4`)**.
5. **Reason:** MVP uses supervisor batch yield/scrap entry.
6. **Implementation Consequences:** None on `P-4` MVP.
7. **Blocks Any Phase?** **No** (post-`P-4` only).

### `MFG-DEC-03` — Lot-Level Cost Accounting & ERP Financial GL Sync
1. **Exact Decision Question:** Include financial GL posting and cost accounting in `P-4` MVP or defer post-MVP?
2. **Available Options:** *Option A:* Defer post-`P-4`. *Option B:* Include in `P-4`.
3. **Technical & Business Impact:** Keeps SaaS billing, operational manufacturing, and financial GL cleanly separated.
4. **Recommended Option:** **Option A (Defer post-`P-4`)**.
5. **Reason:** Prevents turning FlowNexus into a full accounting ERP before core operational SaaS is live.
6. **Implementation Consequences:** `P-4` tracks physical quantities/lots only.
7. **Blocks Any Phase?** **No** (post-`P-4` only).

### `MFG-DEC-04` — External Supplier EDI / Vendor Portal
1. **Exact Decision Question:** Include external supplier login/EDI in `P-4` MVP or defer post-MVP?
2. **Available Options:** *Option A:* Defer post-`P-4`. *Option B:* Include in `P-4`.
3. **Technical & Business Impact:** External vendor auth adds a third security context beyond Platform & Tenant.
4. **Recommended Option:** **Option A (Defer post-`P-4`)**.
5. **Reason:** Internal PO/GRN boundary is sufficient for MVP.
6. **Implementation Consequences:** Purchase Staff record `GoodsReceipt` internally.
7. **Blocks Any Phase?** **No** (post-`P-4` only).

---

## 2. Architecture Decisions & Recommendations

| ID | Decision / Recommendation & Options | Technical & Business Impact | Recommended Option & Reason | Status & Phase Impact |
|---|---|---|---|---|
| **`ARCH-DEC-01`** | Modular Monolith + 3-Phase Transactional Outbox vs. Microservices | Avoids distributed-tx complexity; guarantees at-least-once delivery + idempotency | **Modular Monolith + 3-Phase Outbox** (`V20` + `OutboxDispatcher` + `outbox_consumer_dedup`) | **`IMPLEMENTED — PRODUCT OWNER RATIFICATION PENDING`** (`P-0B` complete & PASS) |
| **`ARCH-DEC-02`** | Enforce acyclic module boundaries & clean `sharedkernel` via ArchUnit (`CR-08`) | Prevents circular coupling & domain events in `sharedkernel` | **Enforce via `ModuleBoundaryTest`** | **`IMPLEMENTED — PRODUCT OWNER RATIFICATION PENDING`** (`P-0B` complete & PASS) |
| **`ARCH-DEC-03`** | `DashboardWidgetDataProvider` SPI owned by `dashboard-engine` (`CR-09`, `CR-13`) | Eliminates `dashboard-engine -> manufacturing` cycles | **SPI + Composition Root Wiring** (`P-3` SPI before `P-4` adapter) | `NEW RECOMMENDATION` — **Blocks `P-3` & `P-4`** |
| **`ARCH-DEC-04`** | Generic AI Publication Ports (`CR-10`) | Keeps `ai-configurator` decoupled from `dashboard-engine` internals | **Generic Publication Ports** (`DashboardConfigPublicationPort`, etc.) | `NEW RECOMMENDATION` — **Blocks `P-2`** |
| **`SAGA-DEC-01`** | `ManufacturingOrderSaga` Orchestration vs. Choreography (`CR-12`) | Deterministic 18-step state, compensation, & correlation vs. scattered event chains | **Orchestration (`ManufacturingOrderSaga`)** with step-scoped local ACID Txs | `NEW RECOMMENDATION` — **Blocks `P-4`** |
