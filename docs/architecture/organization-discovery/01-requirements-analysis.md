# 01 — Requirements Analysis: Organization Architecture Discovery & AI-Assisted Configuration

**Status:** Design Specification (Not Implemented)  
**Module:** `organizationdiscovery` (proposed modular-monolith module)  
**Baseline:** FlowNexus Backend (`Java 21 / Spring Boot 3.3.5 / Flyway V1–V13`), Frontend (`React 18 / TypeScript / Vite`)

---

## 1. Executive Purpose

FlowNexus is an industry-independent, multi-tenant enterprise workflow management SaaS platform. Because every tenant organization has a distinct operating model—ranging from flat startups without formal departments to multi-branch manufacturing plants, software engineering houses, or hospitals—FlowNexus must **never** hardcode departments, teams, designations, custom roles, or workflows for any specific industry.

The **Organization Architecture Discovery & AI-Assisted Configuration** module provides:
1. A structured, conditional **Architecture Setup Wizard** (10 sections) completed by the Organization Admin after organization activation.
2. **Policy & Business Document Collection** (org charts, HR policies, SOPs, approval matrices).
3. An **AI-Assisted Blueprint Generator** that synthesizes questionnaire responses and uploaded documents into a traceable, source-attributed **Proposed Architecture Blueprint**.
4. A **Core vs. Operational Configuration Approval & Versioning Lifecycle** ensuring that AI recommendations never become active permissions or authorization policies without explicit human review and approval.

---

## 2. Existing Repository Baseline & Gap Classification

| Capability | Classification | Existing Codebase Evidence |
|---|---|---|
| Organization provisioning (`PENDING_ACTIVATION`) & Org Admin activation (`ACTIVE`) | **Existing Implemented** | `PlatformOrganizationService`, `Organization`, `OrganizationActivationToken` (`V12`), `ActivateOrganizationPage.tsx` |
| Hybrid RBAC schema & custom tenant roles | **Existing Implemented** | `Role`, `Permission`, `RolePermission`, `TenantUserRole`, `RbacService`, `RbacController`, `V9`–`V11` |
| Department, Team, Membership History & Invitations | **Existing Implemented** | `Department`, `Team`, `MembershipHistory`, `Invitation`, `InvitationService`, `OrganizationController`, `EmployeeController` (`V2`) |
| Append-only platform & tenant audit logging | **Existing Implemented** | `AuditEvent`, `AuditService`, `AuditController` (`V1`) |
| User email verification link system | **Existing Implemented** | `EmailVerificationService`, `EmailVerificationController`, `EmailVerificationToken` (`V13`) |
| Optional / flat org structures (`BusinessUnit`, `Branch`, `Designation`, `EmployeeCategory`) | **Proposed New (Gap)** | `invitations.department_id` and `invitations.team_id` are currently `NOT NULL` in `V2`; no `designations`, `business_units`, or `branches` tables exist |
| Architecture Discovery Wizard & Document Upload | **Proposed New** | Not implemented |
| AI Blueprint Generation & Traceability | **Proposed New** | Not implemented |
| Core vs. Operational Configuration State & Versioning | **Proposed New** | Not implemented (`InvitationService.invite()` does not yet gate on Core Configuration approval) |
| Attribute-based scope beyond `departmentId` | **Existing Partial** | `TenantUserRole.departmentId` exists in `V9`; `teamId`, `branchId`, `businessUnitId` scopes are not yet modeled on `TenantUserRole` |

---

## 3. Business Requirements

- **BR-1 (Industry Independence):** The system must model any industry without hardcoded industry templates, fixed department lists, or fixed job titles.
- **BR-2 (Post-Activation Onboarding):** Architecture Discovery begins *after* Super Admin provisions the org (`PENDING_ACTIVATION`) and the designated Organization Admin activates their account and sets their own password (`ACTIVE`).
- **BR-3 (Core Gate Before Employee Invitations):** Organization Admin must complete and approve **Core Configuration** (structure, employee/designation model, roles/responsibilities, permission mappings, authorization scopes) before employee invitations are enabled.
- **BR-4 (Non-Blocking Operational Configuration):** **Operational Configuration** (workflows, integrations, advanced automation, notifications) may be completed after Core approval and must not block initial employee invitations.
- **BR-5 (AI Safety & Human Authority):** AI-generated proposals are strictly advisory drafts. AI must never directly mutate `roles`, `role_permissions`, `tenant_user_roles`, or `permissions`, and must never invent platform permission keys.
- **BR-6 (Separation of Concepts):** Department, Team, Business Unit, Branch/Location, Designation/Job Title, Employee Category, Role, Permission, Authorization Scope, and Workflow Assignee must remain distinct domain concepts.
- **BR-7 (Versioned & Auditable Configuration):** Every approved configuration is immutable and versioned; edits create a new draft version, require approval before publishing, and never silently expand existing employees' permissions.

---

## 4. Functional Requirements

| ID | Requirement |
|---|---|
| **FR-1** | Provide a 10-section Architecture Setup Wizard with save-draft, resume, conditional branching, and validation. |
| **FR-2** | Support optional organizational units (organizations with no departments, no teams, single-location, or multi-branch). |
| **FR-3** | Support uploading business documents (PDF, DOCX, XLSX/CSV, PNG/JPG) as untrusted evidence inputs with size/MIME validation and tenant-isolated storage. |
| **FR-4** | Generate a structured 10-part **Proposed Architecture Blueprint** attributing every item to `EXPLICIT_ANSWER`, `DOCUMENT_EXTRACTED`, `AI_INFERRED`, or `NEEDS_CLARIFICATION`. |
| **FR-5** | Provide a review UI where Organization Admin can accept, edit, reject, or clarify each proposed item before submitting for approval. |
| **FR-6** | Enforce configuration lifecycle states: `NOT_STARTED`, `IN_PROGRESS`, `PENDING_REVIEW`, `CHANGES_REQUESTED`, `APPROVED`. |
| **FR-7** | Split configuration into `CORE` and `OPERATIONAL` tracks; enforce `CORE == APPROVED` before `InvitationService.invite()` succeeds (future phase). |
| **FR-8** | Materialize approved Core Blueprint items into existing `departments`, `teams`, `roles`, `role_permissions` (and new optional structure/designation tables) transactionally upon approval. |
| **FR-9** | Maintain version history (`v1`, `v2`, ...) with diffing and rollback-by-new-version semantics, recording `AuditEvent` entries on every state transition. |

---

## 5. Non-Functional Requirements

- **NFR-1 (Tenant Isolation):** All discovery drafts, uploaded documents, blueprints, and versions are strictly scoped by server-derived `tenantId` (`TenantContext.requireTenantId()`).
- **NFR-2 (Prompt-Injection & Untrusted Input Defense):** Uploaded documents and free-text answers are treated as untrusted data; AI outputs are validated against strict JSON schemas and platform-controlled `permissions` allowlists.
- **NFR-3 (Idempotency & Concurrency):** Blueprint generation jobs and approval/publish transitions use optimistic locking (`@Version`) and idempotency keys to prevent duplicate materialization.
- **NFR-4 (Auditability & Traceability):** Every blueprint recommendation links to its source question key or document ID + page/section reference; all approvals record actor, timestamp, version, and reason.
- **NFR-5 (ArchUnit Compatibility):** New `organizationdiscovery` module must respect `ModuleBoundaryTest` (no cross-module `.infrastructure` access).

---

## 6. Actors & Use Cases

| Actor | Scope | Primary Use Cases |
|---|---|---|
| **Organization Admin** | `SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN` | Complete Setup Wizard, upload policy documents, trigger AI Blueprint generation, review/edit/clarify proposals, approve & publish Core and Operational configurations, create new versions. |
| **Platform Super Admin** | `SCOPE_PLATFORM` + `ROLE_PLATFORM_SUPER_ADMIN` | View high-level setup status (read-only/support-access gated); never edits tenant RBAC or sets employee passwords. |
| **AI Analysis Engine (Advisory)** | Internal System Worker | Parses questionnaire + sanitized document text to emit structured Blueprint JSON with provenance tags and conflict/gap reports. |
| **Department Manager / Employee** | `SCOPE_TENANT` | Cannot access Architecture Discovery Wizard or approve configurations; invited only after Core Configuration is `APPROVED`. |

---

## 7. Assumptions & Constraints

1. Platform permission keys (`permissions` table seeded in `V9` and future migrations) remain platform-controlled; tenants compose custom roles from allowed permissions.
2. `TenantUser` and `Organization` activation rules (`V12`, `V13`) remain unchanged.
3. No AI provider SDK or external LLM call is implemented in this design phase.

---

## 8. Open Decisions (`PROPOSED FOR PRODUCT OWNER APPROVAL`)

Detailed technical clarifications and options are documented in `06-open-decisions.md`:
- **OD-1 (Revised Option A):** Future migration must make `invitations.department_id` and `invitations.team_id` nullable for departmentless/teamless orgs (PostgreSQL `NOT NULL` cannot be relaxed in Java alone), while backend enforces org-specific rules and preserves FK/relationship checks.
- **OD-2 (Option A):** Single designated Organization Admin approves Core Configuration after mandatory AI/clarification/conflict/permission review gates, with audit logging.
- **OD-3 (Option A + Safeguards):** Async `BlueprintAnalyzer` job lifecycle (`PENDING`, `PROCESSING`, `COMPLETED`, `FAILED`, `CANCELLED`), schema/allowlist validation, and explicit `RULE_BASED_FALLBACK` labelling.
- **OD-4 (Option A):** Single primary department/team retained in v1; multi-unit membership deferred with mandatory Admin acknowledgment.
- **OD-5 (Revised Option A):** Distinguish `ADMIN_APPROVED`, `LEGACY_GRANDFATHERED`, and `AI_PROPOSED` without misrepresenting legacy orgs as Wizard-completed.
- **OD-6 (Revised Option A):** Separate added/removed permission diff, explicit expansion confirmation, immediate revocation enforcement, and session/refresh-token invalidation.
