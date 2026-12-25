# LLD-03 — Organization Structure Management: Overview

- **Document:** `LLD-03-OVERVIEW.md`
- **Version:** `1.0`
- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Date:** 2026-12-21
- **Baseline:**
  - [ORGANIZATION-STRUCTURE-GAP-ANALYSIS.md](file:///E:/Nexora%20v.1/docs/architecture/organization-structure/ORGANIZATION-STRUCTURE-GAP-ANALYSIS.md)
  - LLD-02 Designation Management v1.5 ([LLD-02-FINAL-ACCEPTANCE.md](file:///E:/Nexora%20v.1/docs/architecture/organization-discovery/LLD-02-FINAL-ACCEPTANCE.md))
  - Frontend QA Baseline ([FLOWNEXUS-CHROME-FRONTEND-VERIFICATION.md](file:///E:/Nexora%20v.1/docs/qa/FLOWNEXUS-CHROME-FRONTEND-VERIFICATION.md), [FLOWNEXUS-FRONTEND-FUNCTIONAL-COMPLETION-REPORT.md](file:///E:/Nexora%20v.1/docs/qa/FLOWNEXUS-FRONTEND-FUNCTIONAL-COMPLETION-REPORT.md))

> **Documentation Only:** This specification defines the approved target design for LLD-03. No Java code, React components, or Flyway migrations (`V19+`) have been implemented yet.

---

## 1. Purpose & Industry-Independent Design Goal

FlowNexus serves diverse tenant organizations without hardcoding industry-specific hierarchies:
- **Manufacturing Enterprise:** Multiple `Business Units` (e.g., Snacks, Beverages), `Branches` (Regional Plants), `Locations` (Factory A, Factory B), `Departments` (Production, Quality, Maintenance), and `Teams` (Shift A, Packaging).
- **IT / Software Company:** Flat `Departments` (Engineering, Finance, DevOps, Management) directly under the `Organization`, multiple `Teams`, `Locations` (HQ Office, Remote Hub), and **zero** `Business Units` or `Branches`.
- **Service / Hybrid Enterprise:** Mixed structure where some `Departments` belong to a `Business Unit` and shared-service `Departments` (e.g., HR, Legal) sit directly under the `Organization`.

Every structural layer beyond `Organization` is optional (`0..*`) and tenant-configured.

---

## 2. Approved Product Owner Decisions (Authoritative)

| ID | Approved Rule | Architectural Impact |
|---|---|---|
| **OS-DEC-01** | Business Units, Branches, and Locations are always available as optional catalogs (`0..*`). | No per-tenant enable/disable toggle required; unused catalogs remain empty. |
| **OS-DEC-02** | Departments may exist directly under an Organization (`business_unit_id IS NULL`) or under a Business Unit. Mixed structures are supported. | `departments.business_unit_id` is nullable; composite FK `(tenant_id, business_unit_id)` enforced when non-null. |
| **OS-DEC-03** | `Department ↔ Location` is many-to-many (`department_locations`). `Team ↔ Location` is optional. | `department_locations` join table; optional nullable `teams.location_id`. |
| **OS-DEC-04** | A `Location` may belong directly to an Organization (`branch_id IS NULL`) or optionally to a `Branch`. | `locations.branch_id` is nullable; composite FK `(tenant_id, branch_id)` enforced when non-null. |
| **OS-DEC-05** | Primary department/team membership first; secondary/matrix memberships are deferred. | `tenant_users` + `membership_history` remain single-primary-assignment per active period. |
| **OS-DEC-06** | On employee transfer, automatically revoke old scoped non-organization role grants. New scoped grants must be explicitly assigned; never auto-grant permissions from destination department. | Transfer transaction revokes non-`ORGANIZATION` `TenantUserRoleScope` rows (`REVOKED`) via port. |
| **OS-DEC-07** | Archiving an organizational unit is allowed even when existing workflow instances reference it. Historical instances continue safely; new assignments and new workflow definitions cannot select archived units. | Archive blocks active child units/employees/pending invitations, NOT historical workflow instances. |
| **OS-DEC-08** | Authorization scope matching uses exact-ID matching only. No implicit downward inheritance from `BUSINESS_UNIT` to `BRANCH`/`LOCATION`/`DEPARTMENT`/`TEAM`. | Preserves `AuthorizationScopeEvaluator` exact-ID switch semantics; fail-closed. |
| **OS-DEC-09** | Reporting hierarchy (`manager_id` / `reporting_relationships`) is deferred. | Out of scope for LLD-03; no reporting tables or columns added. |

---

## 3. Document Index

1. [LLD-03-OVERVIEW.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-OVERVIEW.md) — Scope, goals, PO decisions, and document map.
2. [LLD-03-DATABASE-DESIGN.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-DATABASE-DESIGN.md) — Forward-only `V19`/`V20` DDL, composite FKs, exclusion constraints, indexes.
3. [LLD-03-BACKEND-DESIGN.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-BACKEND-DESIGN.md) — Modules, entities, ports, services, repositories, DTOs, Core Config invalidation.
4. [LLD-03-AUTHORIZATION-DESIGN.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-AUTHORIZATION-DESIGN.md) — Hybrid RBAC, exact-ID `BUSINESS_UNIT`/`BRANCH`/`LOCATION` scopes, fail-closed guarantees.
5. [LLD-03-EMPLOYEE-TRANSFER-LIFECYCLE.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-EMPLOYEE-TRANSFER-LIFECYCLE.md) — Atomic 10-step employee transfer, history monotonicity, scope revocation.
6. [LLD-03-ARCHIVE-AND-HISTORY-POLICY.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-ARCHIVE-AND-HISTORY-POLICY.md) — Terminal `ACTIVE → ARCHIVED` lifecycle, parent-child rules, workflow preservation.
7. [LLD-03-API-SPECIFICATION.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-API-SPECIFICATION.md) — REST endpoints, request/response schemas, HTTP status & error mapping.
8. [LLD-03-FRONTEND-DESIGN.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-FRONTEND-DESIGN.md) — Industry-independent Org Admin UI, Transfer UX, responsive & error-state design.
9. [LLD-03-TRANSACTION-AND-CONCURRENCY-DESIGN.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-TRANSACTION-AND-CONCURRENCY-DESIGN.md) — Global lock order, `saveAndFlush` history protocol, deadlock prevention.
10. [LLD-03-TEST-STRATEGY.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-TEST-STRATEGY.md) — Unit, ArchUnit, PostgreSQL 16 concurrency/constraint, API, and Chrome E2E test plan.
11. [LLD-03-RISKS-AND-OPEN-QUESTIONS.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-RISKS-AND-OPEN-QUESTIONS.md) — Technical risks, edge cases, and non-blocking clarifications for PO review.
12. [LLD-03-FINAL-DESIGN-REVIEW-REPORT.md](file:///E:/Nexora%20v.1/docs/lld/LLD-03-Organization-Structure/LLD-03-FINAL-DESIGN-REVIEW-REPORT.md) — Traceability, compatibility, security, and final review summary.
