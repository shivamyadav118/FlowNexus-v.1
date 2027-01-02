# FlowNexus — Existing System Integrity Audit, Requirements Gap Analysis & Architecture Strategy

**Reference Vision:** `FlowNexus_Previous_Chat.pdf` (Manufacturing-first, AI-configured Digital Organization Platform)  
**Audit Date:** 2026-12-29  
**Mode:** Strict Read-Only Investigation & Architecture Strategy (zero code, migration, or config changes made)

---

## 1. Executive Summary

FlowNexus currently possesses a **strong, production-grade SaaS platform core** (multi-tenant isolation, JWT authentication, hybrid scoped RBAC, dual-mode SMTP/Brevo REST email delivery, versioned workflow definitions & graph validation, pessimistic-locked workflow runtime with `ALL`/`ANY_ONE` parallel joins, SLA tracking, and immutable auditing) backed by **19 Flyway migrations (`V1`–`V19`)**, **11 Spring Boot modules** enforced by ArchUnit (`ModuleBoundaryTest`), and **106 passing automated H2/unit/ArchUnit tests** (plus PostgreSQL 16 verification suites).

However, compared against the full product vision in `FlowNexus_Previous_Chat.pdf`, **the platform is currently a horizontal workflow & identity foundation (~30–35% of the total target vision)** rather than a Manufacturing-first, AI-configured Digital Organization Platform:
- **Verified Strongholds:** Multi-tenancy, Auth, Hybrid RBAC, Workflow Runtime, LLD-04 Workflow Definition Backend, Audit, and Render/Docker infrastructure.
- **Partial Foundations:** Organization Structure (flat `Department`/`Team`/`Designation` — LLD-03 unimplemented), Workflow Designer UI (Phase 2B missing), Employee Applications (generic forms work, templates missing), Outbox (no background worker), Attachments (metadata-only).
- **Completely Missing:** AI Organization Configurator, Document Intelligence & MongoDB store, Dynamic Dashboard Engine (current dashboards are role-hardcoded), Manufacturing business capabilities (Products/BOM, Inventory/Purchase, Sales Orders, Production/Capacity, Quality, Dispatch/Invoicing), and React Native mobile app.

**Strategic Verdict:** **Option B (Refactor Selected Modules + Build New Capabilities)** on the existing Spring Boot Modular Monolith + PostgreSQL 16 + MongoDB (for document intelligence) is the optimal path. A full rewrite is unnecessary and would discard a thoroughly tested security and workflow core.

---

## 2. Supporting Reports

1. **[FLOWNEXUS-REQUIREMENTS-GAP-MATRIX.md](file:///e:/Nexora%20v.1/docs/architecture/FLOWNEXUS-REQUIREMENTS-GAP-MATRIX.md)** — Detailed 18-area requirements vs. implementation matrix with exact code/test evidence.
2. **[FLOWNEXUS-EXISTING-MODULE-CLASSIFICATION.md](file:///e:/Nexora%20v.1/docs/architecture/FLOWNEXUS-EXISTING-MODULE-CLASSIFICATION.md)** — `KEEP` / `REFACTOR` / `REPLACE` / `BUILD NEW` classification for every module.
3. **[FLOWNEXUS-TARGET-ARCHITECTURE-STRATEGY.md](file:///e:/Nexora%20v.1/docs/architecture/FLOWNEXUS-TARGET-ARCHITECTURE-STRATEGY.md)** — Deep-dives (AI Configurator, Org Structure, Dynamic Dashboards, Workflow Engine, Manufacturing Domain), Options A–D comparison, and Mermaid target architecture.
4. **[FLOWNEXUS-IMPLEMENTATION-ROADMAP.md](file:///e:/Nexora%20v.1/docs/architecture/FLOWNEXUS-IMPLEMENTATION-ROADMAP.md)** — Sequenced implementation roadmap (`P-0` through `P-7`) with dependencies and acceptance criteria.
5. **[FLOWNEXUS-TECHNICAL-RISK-REGISTER.md](file:///e:/Nexora%20v.1/docs/architecture/FLOWNEXUS-TECHNICAL-RISK-REGISTER.md)** — Prioritized `P0`–`P3` technical, security, and operational risks.

---

## 3. Existing Architecture Assessment (Phase 2)

1. **Application Structure:** Spring Boot 3.3.5 / Java 21 modular monolith (`com.flownexus.modules.*` + `sharedkernel`) with 11 modules (`attachments`, `audit`, `billing`, `dashboards`, `identity`, `notifications`, `organization`, `platform`, `sla`, `workflowdefinition`, `workflowruntime`) and 18 REST controllers. ArchUnit (`ModuleBoundaryTest`) prevents cross-module `.infrastructure` access and `sharedkernel` upward dependencies.
2. **Request Flow & Auth:** React 18 SPA (`apps/web`) sends `/api/*` requests (proxied via Vite in dev or `nginx.conf.template` on Render) to stateless Spring Security (`SecurityConfig`). `JwtAuthenticationFilter` parses JWTs, sets `AuthenticatedPrincipal` + `TenantContext`, and separates `SCOPE_PLATFORM` (`/api/platform/**`) from `SCOPE_TENANT` (`/api/**`).
3. **Tenant Isolation & RBAC:** Every tenant table carries `tenant_id` with composite `(tenant_id, id)` FKs (`V1`–`V19`). `AuthorizationScopeEvaluator` evaluates `Role`, `Permission`, and `TenantUserRoleScope` (`ORGANIZATION`, `DEPARTMENT`, `ASSIGNED_ONLY`, `REQUESTER_OWNED`), ensuring department membership never implicitly grants permissions.
4. **Workflows & Concurrency:** `WorkflowDefinitionService` + `WorkflowGraphValidator` manage draft/validate/publish/deep-copy (`WF-DEC-01`/`03`). `WorkflowRuntimeService` uses pessimistic locking (`findByIdAndTenantIdForUpdate`) for `ALL` and `ANY_ONE` parallel joins (`WF-DEC-02`) and atomic `UPDATE ... WHERE status = 'QUEUED'` for task claiming.
5. **Known Architectural Bottlenecks & Weaknesses:**
   - `DashboardController` / `DashboardService` and frontend `*Dashboard.tsx` pages are hardcoded to `ORG_ADMIN`, `DEPT_MANAGER`, and `EMPLOYEE` roles.
   - `ConditionEvaluator` supports only single binary comparisons (`field op literal`).
   - `NotificationService` has no `@Scheduled` outbox retry worker; `AttachmentService` has no binary storage backend.
   - Zero AI, document parsing, MongoDB, or manufacturing domain modules exist.

---

## 4. Final Decision Review (10-Point Summary)

1. **Estimated Implementation Completeness (~30–35% of target vision):**
   - *Methodology:* Weighted across the 18 requirement areas in `FLOWNEXUS-REQUIREMENTS-GAP-MATRIX.md`: 5 areas are **Fully Implemented** (Multi-tenancy, Auth, RBAC, Audit/Versioning, Deployment), 7 are **Partially Implemented** (Org Structure, Dept/Employee Lifecycle, Workflow Engine/Designer, Employee Apps, Notifications/Outbox, Attachments, Analytics), 1 **Needs Refactoring/Replacement** (Dynamic Dashboards), and 5 are **Not Implemented** (AI Configurator, Document Intelligence/MongoDB, Manufacturing Capabilities, React Native Mobile).
2. **Modules to KEEP Unchanged:** `sharedkernel`, `platform`, `identity` (minor scope-enum extension later), `audit`, `billing` (SaaS only), `sla`.
3. **Modules to REFACTOR:** `organization` (implement LLD-03 hierarchy & transfers), `workflowdefinition` & `workflowruntime` (templates, compound conditions, domain-event triggers, `DEF-P5-02`/`03`), `notifications` (add `@Scheduled` outbox worker), `attachments` (add object-storage binary adapter).
4. **Modules to REPLACE:** `dashboards` (`DashboardController` / `DashboardService` + static role-hardcoded frontend dashboard views) → replace with a permission-driven **Dynamic Dashboard Engine** (Widget + Operation Registry).
5. **Modules to BUILD FROM SCRATCH:** `apps/web` Workflow Designer UI (LLD-04 Phase 2B), `doc-intelligence` (PDF/DOCX/XLSX/OCR + MongoDB), `ai-configurator` (proposal generation + admin review/publish), `manufacturing` (Catalog/BOM, Inventory/Purchase, Sales Orders, Production/Capacity, Quality, Dispatch/Invoicing), and React Native mobile app.
6. **Most Important Architectural Weaknesses:** (a) Total absence of manufacturing domain models, (b) Role-hardcoded dashboard layer, (c) Missing object storage + MongoDB document intelligence pipeline, (d) Single-predicate `ConditionEvaluator` and manual outbox dispatch.
7. **Can the Existing System Evolve?** **Yes.** Its multi-tenant database constraints, ArchUnit-enforced module boundaries, scoped RBAC, and versioned workflow engine are directly reusable foundations.
8. **Recommended Architecture:** **Option B — Refactor Selected Modules & Build New Capabilities** inside the Spring Boot Modular Monolith, keeping PostgreSQL 16 for transactional data and introducing MongoDB solely for unstructured document intelligence and AI extraction traces.
9. **First Implementation Phase:** **Phase P-0 (Stabilization & LLD-04 Phase 2B Workflow Designer UI)** — close `DEF-P5-02`/`03`, add the `@Scheduled` outbox worker, and ship the Org Admin Workflow Designer UI so the existing workflow backend is usable end-to-end before LLD-03 (`P-1`) and Dynamic Dashboards (`P-2`).
10. **Decisions Requiring Product Owner Approval Before Implementation:**
    - Approve **`WF-DEC-04`** (whether parallel rejection emits per-task `AUTO_CANCELLED_REJECTION` history).
    - Approve **MongoDB** hosting/provisioning strategy for Render (`doc-intelligence`) and **Object Storage** provider (S3 vs. Cloudflare R2).
    - Approve **LLM provider** choice (Gemini API vs. OpenAI) and tenant AI cost/quota policy for `ai-configurator`.
    - Confirm **Phase P-0 → P-1 → P-2 → P-3 → P-4 → P-5/P-6** execution priority.

---

**Audit Complete.** Stopped as instructed; awaiting Product Owner review and approval before any implementation begins.
