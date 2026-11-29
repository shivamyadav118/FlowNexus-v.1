# Flow Nexus — Phased Implementation Plan (Adjusted for Actual Repository)

Base reference: **Flow Nexus Kiro IDE Implementation Plan v0.1** (14 pages).  
Behavioral reference: **Flow Nexus High-Level & Detailed System Design (HLD + LLD / SLD) Draft v0.1** (14 pages).

---

## Adjustment Summary (From Phase 0 Discovery)

1. **Greenfield Reality:** The workspace `e:\Nexora v.1` is currently empty (0 files, no existing Spring Boot or React codebase). The "existing modular monolith" described in the prior audit is not present here.
2. **Phase 1 Adjustment:** Unless an existing codebase is imported into `e:\Nexora v.1` before Phase 1 starts, Phase 1 must begin with **minimal greenfield scaffolding** following HLD §13.1 (`apps/api` with Java 21 + Spring Boot 3.3.x + PostgreSQL/Flyway + ArchUnit/JUnit 5, `infra/local` for local PostgreSQL, and `apps/web` shell only if needed) alongside the Phase 1 security/tenant/audit foundation.
3. **No Change to Product Behavior or Phase Order:** Phases 1–9 preserve the exact dependency order and acceptance gates from `Flow Nexus Kiro IDE Implementation Plan v0.1`.

---

## Phase Overview & Dependency Order

| Phase | Name | Depends On | Primary Goal |
|---|---|---|---|
| **0** | Repository discovery and implementation baseline | — | Establish actual workspace state, stack, traceability, and baseline docs without changing code. *(Complete)* |
| **1** | Tenant, identity, authorization, and audit foundation | Phase 0 (+ repo import or greenfield scaffold decision) | Scaffold baseline (if greenfield) and implement/harden `PLATFORM` vs `TENANT` separation, server-derived tenant context, session/token revocation hooks, append-only audit foundation, and architecture-boundary checks. |
| **2** | Organization, department, team, invitations, and employee lifecycle | Phase 1 | Organization > Department > Team > Employee (single dept + single team), membership history, archive rules, configurable-expiry invitations, scoped deactivation/reactivation with open-work reassignment. |
| **3** | Workflow authoring, forms, conditions, and publication | Phases 1–2 | Draft/validate/publish/archive workflows, immutable published versions, form schemas (`text`, `number/amount`, `date`, `dropdown`, `file upload`), destination department + role queue, phase policies, conditions. |
| **4** | Drafts and core workflow runtime | Phase 3 | Single-path lifecycle: draft save/edit/submit, version pinning & snapshot, edit lock during approval, claim, approve, reject (reason OR explanation), cancel (category AND explanation), send-back (SLA continues). |
| **5** | Role queues, conditional paths, parallel branches, and joins | Phase 4 | Race-safe `QUEUED -> CLAIMED`, claim-timeout & post-claim escalations, conditional routing, parallel splits with durable branch lineage IDs, `ALL` joins, parallel all-approver / immediate-reject semantics, idempotency. |
| **6** | SLA, reminders, notifications, and attachments | Phases 3–5 | Org calendar/timezone & SLA bounds, reminder/escalation targets, in-app/email channels, transactional outbox + Kafka idempotent consumers, private object storage + short-lived authorized attachment URLs. |
| **7** | Organization lifecycle, Super Admin, support access, and dashboards | Phases 1–6 | Org suspension/reactivation (pause execution, keep SLA running, per-run Admin review), normal & emergency support access with audit review, role-aware dashboards. |
| **8** | Organization-level billing foundation | Phase 7 + agreed commercial model | Org-scoped billing account/plan linkage and views (no invented rates or per-employee billing). |
| **9** | Release readiness and operational hardening | Phases 0–8 (selected release scope) | Security/concurrency review, runbooks, backup/restore, rollback strategy, release checklist, full automated checks. |

## Deferred Scope (Excluded from Phases 0–9)
- AI analysis of request attachments.
- AI-assisted workflow generation.
- AI provider/model selection, prompt design, token pricing, AI cost allocation.
- Detailed active-user or bot-run metering and commercial rate calculations.
- Unconfirmed tax, payment processor, proration, credit, and invoice policies.
