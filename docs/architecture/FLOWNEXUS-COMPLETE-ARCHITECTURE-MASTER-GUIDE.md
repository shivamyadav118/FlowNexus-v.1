# FlowNexus — Complete Architecture & System Evolution Master Guide (Authoritative Entry Point)

**Version:** `2.1`  
**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL`  
**Date:** `2026-12-30`  
**Scope:** Authoritative centralized entry point consolidating all 11 companion architecture, design, contract, roadmap, governance, readiness, and traceability documents (`CR-01`–`CR-18`, `OUTBOX-01`). Each document starts under its own dedicated top-level heading (`# Document N: ...`).

---

## Table of Contents

- [Document 1: Final Integrated Architecture Blueprint](#document-1-final-integrated-architecture-blueprint)
- [Document 2: Final Module Architecture](#document-2-final-module-architecture)
- [Document 3: End-to-End Integration Design](#document-3-end-to-end-integration-design)
- [Document 4: System Integration Contracts](#document-4-system-integration-contracts)
- [Document 5: Final Implementation Dependency Roadmap](#document-5-final-implementation-dependency-roadmap)
- [Document 6: Architecture Decision Register](#document-6-architecture-decision-register)
- [Document 7: Architecture Review and Correction Report](#document-7-architecture-review-and-correction-report)
- [Document 8: Final Architecture Consistency and Acceptance Report](#document-8-final-architecture-consistency-and-acceptance-report)
- [Document 9: Consolidated Product Owner Decision Sheet](#document-9-consolidated-product-owner-decision-sheet)
- [Document 10: Implementation Readiness and Baseline Assessment](#document-10-implementation-readiness-and-baseline-assessment)
- [Document 11: Architecture Traceability Matrix](#document-11-architecture-traceability-matrix)

---

# Document 1: Final Integrated Architecture Blueprint

**Source:** `docs/architecture/FLOWNEXUS-FINAL-INTEGRATED-ARCHITECTURE-BLUEPRINT.md` (`v2.0`)

## 1.1 Four Major Product Areas (Industry-Independent, Manufacturing-First)
1. **Platform Administration (`/platform-login`, `/platform/dashboard`):** `SCOPE_PLATFORM` (`flownexus-platform` JWT audience, `fn_platform_refresh` cookie). Organization provisioning, activation/suspension, SaaS subscriptions (`billing`), support access, platform audit, system health, and (`P-2`) AI provider/usage/cost analytics.
2. **Organization Administration (`/dashboard/org-admin`):** `OrganizationSettings` (`designation_enabled` defaults to `false` per `CR-14`), Core Config 5-item approval gate, Departments, Teams, Designations, Employees & Invitations, Custom RBAC Roles/Permissions/Scopes, Workflows, Approvals, Analytics, and (`P-1`) Business Units, Branches, Locations.
3. **Employee Application (`/dashboard/employee`, `/dashboard/dept-manager`):** My Overview, My Tasks, Start Workflow, My Drafts, Requests/Approvals, Notifications, My Profile (+ `P-3` Calendar & Team Collaboration). Leave, purchase, complaints, resignation, asset, and material requests ALL use the single generic workflow engine.
4. **AI-Configured Organization (`P-2`):** `Document Ingestion -> Extraction -> Proposal -> Versioning -> Deterministic Validation -> Human Review -> Approval -> Publication -> Audit`. AI never mutates active production configuration directly.

## 1.2 Security, Database, Frontend & Testing Highlights
- **Security:** `SecurityConfig` isolates `/api/platform/**` from `/api/**`. `AuthorizationScopeEvaluator` (`identity`) enforces exact-ID scope matching and deny-by-default. Department membership alone never grants permissions.
- **Database (PostgreSQL 16.14):** `V1`–`V19` historical baseline (`V1`–`V10`, `V12`–`V14`, `V16`–`V17`, `V19` + PG `V11`, `V15`, `V18`); `V20` (`P-0B` Outbox + Dedup) and `V21`/`V22` (`P-1` LLD-03) applied and verified. Planned future migrations (if schema changes are needed): `V23` (`P-2`), `V24` (`P-3`), `V25` (`P-4`), `V26` (`P-5`). **MongoDB is NOT required** (`PostgreSQL JSONB + S3 Object Storage` recommended).
- **Frontend (`apps/web`):** React 18.3.1 + TypeScript 5.6 + Vite; capability-driven navigation; backend authorization remains authoritative.
- **Real PG 16.14 Tests Required:** Exclusion constraints, `FOR UPDATE` / `FOR UPDATE SKIP LOCKED` concurrency, Flyway migrations, Outbox lease recovery, and atomic inventory reservations.

---

# Document 2: Final Module Architecture

**Source:** `docs/architecture/FLOWNEXUS-FINAL-MODULE-ARCHITECTURE.md` (`v2.0`)

- **Modular Monolith:** Single Spring Boot 3.3.5 / Java 21 deployable enforced by `ModuleBoundaryTest` (ArchUnit).
- **`sharedkernel` Purity (`CR-08`):** Generic primitives only (`TenantContext`, `AuthenticatedPrincipal`, `AuthorizationEvaluator`, `EmailProvider`, `DomainEntityRef`, `OutboxEnvelope`). Zero business events (`WorkflowOutcomeEvent` in `workflowruntime.api`; `ManufacturingOrderEvent` in `manufacturing.api`).
- **Acyclic SPI (`CR-09`, `CR-13`):** `dashboard-engine` owns `DashboardWidgetDataProvider` SPI (delivered in `P-3` before `manufacturing` implements its adapter in `P-4`). Business modules implement read-only adapters wired at `app-bootstrap`.
- **AI Publication Ports (`CR-10`):** `ai-configurator` uses generic `OrganizationStructurePublicationPort`, `WorkflowDefinitionPublicationPort`, and `DashboardConfigPublicationPort`.
- **15 Modules:** `sharedkernel`, `app-bootstrap`, `platform`, `identity`, `organization`, `audit`, `notifications`, `workflowdefinition`, `workflowruntime`, `sla`, `document-intelligence`, `ai-configurator`, `dashboard-engine`, `reporting-export`, `manufacturing` (plus existing `attachments` & `billing` SaaS subscriptions).

---

# Document 3: End-to-End Integration Design

**Source:** `docs/architecture/FLOWNEXUS-END-TO-END-INTEGRATION-DESIGN.md` (`v2.0`)

- **Flow A:** Onboarding with `designation_enabled = false` (`CR-14`) + Outbox email dispatch (`P-0B`).
- **Flow B:** AI Document Ingestion -> Immutable `ProposalVersion` -> Human Approval -> Generic Publication Ports (`CR-04`, `CR-10`).
- **Flow C (`ManufacturingOrderSaga` — `CR-01`, `CR-12`, `CR-15`, `CR-18`):** Orchestrated 18-step Saga for 10,000 Fans Order with step-scoped local ACID transactions (never external workflow/network calls inside a DB Tx), state-transition table, failure scenarios A–K, and all 19 manufacturing invariants (partial/dup receipts, reservations, expiration, WO cancel, partial production, yield/scrap/rework, QC, rejected goods, finished goods, lot/serial traceability, partial/dup dispatch, order cancel, compensation failure, reconciliation).
- **Flow D & E:** Workflow Runtime (`findByIdAndTenantIdForUpdate`) & SLA + Dynamic Dashboard `DashboardWidgetDataProvider` SPI.

---

# Document 4: System Integration Contracts

**Source:** `docs/architecture/FLOWNEXUS-SYSTEM-INTEGRATION-CONTRACTS.md` (`v2.0`)

- **REST & OpenAPI:** DTO isolation (no JPA entities exposed), `CorrelationIdFilter`, `GlobalExceptionHandler`, `Idempotency-Key`, pagination.
- **3-Phase Transactional Outbox (`CR-15`, `CR-16`, `OUTBOX-01`):**
  1. `Tx A` (Claim & Lease via `FOR UPDATE SKIP LOCKED`, `IN_FLIGHT`, `locked_by`, `lease_expires_at`, `attempt_count++`).
  2. `External Dispatch` (Zero DB Tx held, bounded worker pool).
  3. `Tx B` (Ack `DISPATCHED`, `RETRY_SCHEDULED` with jittered exponential backoff, or `DEAD_LETTER`).
- **Recovery & Dedup:** Expired lease sweeper, worker restart resilience, **at-least-once delivery + idempotent consumers** (`UNIQUE (tenant_id, event_id, consumer_name)` in `outbox_consumer_dedup` handling producer-crash-before-ack), DLQ replay auth (`OUTBOX_DLQ_REPLAY` / Super Admin), worker `TenantContext`, Micrometer observability.
- **HTTP Read Rule:** `@Transactional(readOnly = true)` with zero write locks or outbox writes.

---

# Document 5: Final Implementation Dependency Roadmap

**Source:** `docs/architecture/FLOWNEXUS-FINAL-IMPLEMENTATION-DEPENDENCY-ROADMAP.md` (`v2.0`)

Execution order: **`P-0A (COMPLETED) -> P-0B (COMPLETED) -> P-1 (LLD-03, Verified on Branch) / P-2 (AI Configurator, AFTER REQUIRED DECISIONS) -> P-3 (Dashboard SPI + Designer UI) -> P-4 (Manufacturing MVP + Mfg Adapter) -> P-5 (Reporting & Export)`**.
- **`P-0A` (`CR-11`) — `COMPLETED`:** Fixed & PG16-verified `DEF-P5-01` (`enterPhase` + `resubmit` SLA start), `DEF-P5-02` (`rejectTask` early `IN_PROGRESS` guard), `DEF-P5-03` (`amount >> 1000` validator).
- **`P-0B` (`V20`) — `COMPLETED`:** Outbox 3-phase worker (`OutboxClaimService`/`OutboxDispatcher`/`OutboxAckService`), `outbox_consumer_dedup`, `sharedkernel` `CR-08` contracts, DLQ replay API, `ModuleBoundaryTest` 5 rules.
- **`P-1` (`V21`–`V22`) — `NEXT` (Implemented & Verified on Branch):** `LLD-03` Organization Structure + Transfer (`OS-DEC-06`, `OS-DEC-09` deferred).
- **`P-2` (`V23`+):** `document-intelligence` + `ai-configurator` (**AFTER REQUIRED DECISIONS**: `AI-WF-DEC-01`, `CONF-01`, `INFRA-DEC-01`, `ARCH-DEC-04`).
- **`P-3` (`V24`+):** `dashboard-engine` (`DashboardWidgetDataProvider` SPI delivered before `P-4` per `CR-13`) + Visual Workflow Designer UI (**AFTER DEPENDENCIES**).
- **`P-4` (`V25`+):** Manufacturing MVP (21 capabilities) + `ManufacturingOrderSaga` + `MfgWidgetAdapter` (**AFTER DASHBOARD SPI**).
- **`P-5` (`V26`+):** `reporting-export` + load/DR hardening (**FINAL REPORTING PHASE**).

---

# Document 6: Architecture Decision Register

**Source:** `docs/architecture/FLOWNEXUS-ARCHITECTURE-DECISION-REGISTER.md` (`v2.0`)

- **Approved (Preserved):** `PO-DEC-01`–`05`, `OS-DEC-01`–`09` (`OS-DEC-09` reporting hierarchy deferred), `WF-DEC-01`–`03`, `LLD-02 v1.5` (`designation_enabled = false` default), `LLD-04`.
- **Pending PO Approval:** `WF-DEC-04` (non-blocking), `AI-WF-DEC-01` (gates `P-2` AI workflows), `CONF-01` (gates `P-2` all AI org/config proposals), `INFRA-DEC-01`–`02`, `MFG-DEC-01`–`04`.
- **Architecture Decisions / Recommendations:** `ARCH-DEC-01`–`02` (`IMPLEMENTED — PRODUCT OWNER RATIFICATION PENDING`), `ARCH-DEC-03`–`04`, `SAGA-DEC-01` (`NEW RECOMMENDATION`).

---

# Document 7: Architecture Review and Correction Report

**Source:** `docs/architecture/FLOWNEXUS-ARCHITECTURE-REVIEW-AND-CORRECTION-REPORT.md` (`v2.0`)

All **`CR-01` through `CR-18`** and **`OUTBOX-01`** are **RESOLVED** across the 12-document suite.

---

# Document 8: Final Architecture Consistency and Acceptance Report

**Source:** `docs/architecture/FLOWNEXUS-FINAL-ARCHITECTURE-CONSISTENCY-AND-ACCEPTANCE-REPORT.md` (`v2.0`)

**Status:** `ARCHITECTURE_FINALIZED_READY_FOR_PRODUCT_OWNER_APPROVAL` — All cross-document checks pass (no cycles, no business events in `sharedkernel`, no SPI scheduled after consumer, no network calls in DB transactions, honest baseline).

---

# Document 9: Consolidated Product Owner Decision Sheet

**Source:** `docs/architecture/FLOWNEXUS-PRODUCT-OWNER-DECISION-SHEET.md` (`v1.0`)

Consolidates all 14 pending decisions and recommendations (`WF-DEC-04`, `AI-WF-DEC-01`, `CONF-01`, `INFRA-DEC-01`–`02`, `MFG-DEC-01`–`04`, `ARCH-DEC-01`–`04`, `SAGA-DEC-01`) with options, impact, recommended option, consequences, and phase-blocking status for single-pass PO sign-off.

---

# Document 10: Implementation Readiness and Baseline Assessment

**Source:** `docs/architecture/FLOWNEXUS-IMPLEMENTATION-READINESS-AND-BASELINE-ASSESSMENT.md` (`v1.0`)

Source-verified post-`P-0B` inventory of `E:\Nexora v.1`:
- **Implemented & Verified (`P-0A`, `P-0B`, `P-1`):** `platform`, `identity`, `organization` (`LLD-03` `BusinessUnit`/`Branch`/`Location`/`DepartmentLocation` + `transfer`), `audit`, `attachments`, `billing` (SaaS), `dashboards` (basic), `sharedkernel` (`CR-08` contracts + dual email), `workflowdefinition`/`workflowruntime` (`DEF-P5-01/02/03` resolved), `notifications` (3-phase Outbox worker, lease sweeper, DLQ replay, `outbox_consumer_dedup`), `V1`–`V22` migrations, `render.yaml` + `nginx.conf.template`, `ModuleBoundaryTest` (5 ArchUnit rules).
- **Partial:** `apps/web` (`DeptManagerDashboard` has placeholder text for `workflows`/`sla`; visual Workflow Designer UI remains pending for `P-3`).
- **Planned / Future:** `document-intelligence`/`ai-configurator` (`P-2`), `dashboard-engine` SPI (`P-3`), `manufacturing` (`P-4`), `reporting-export` (`P-5`).

---

# Document 11: Architecture Traceability Matrix

**Source:** `docs/architecture/FLOWNEXUS-ARCHITECTURE-TRACEABILITY-MATRIX.md` (`v1.0`)

Maps `REQ-PLAT-01`, `REQ-AUTH-01`, `REQ-RBAC-01`, `REQ-DESIG-01`, `REQ-WF-01`, `REQ-OBX-01`, `REQ-ORG-02`, `REQ-AI-01`, `REQ-DASH-01`, `REQ-MFG-01`, and `REQ-REP-01` end-to-end across `Module -> Contract -> Database -> Authorization -> Test Coverage -> Implementation Phase`.
