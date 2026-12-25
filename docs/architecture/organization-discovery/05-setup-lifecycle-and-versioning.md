# 05 — Setup Lifecycle, Core/Operational Tracks, and Configuration Versioning

**Status:** Design Specification (Not Implemented)

---

## 1. End-to-End Onboarding & Discovery Lifecycle

1. **Super Admin Provisioning (Phase 5.2 — Implemented):** Organization created in `PENDING_ACTIVATION`; activation email sent to designated Org Admin.
2. **Organization Admin Activation (Phase 5.3 — Implemented):** Admin sets password via `/activate-organization`; `TenantUser` (`ROLE_TENANT_ORG_ADMIN`) created; Organization becomes `ACTIVE`.
3. **Architecture Setup Wizard Entry:** Org Admin logs into `/dashboard/org-admin`. Both `CORE` and `OPERATIONAL` configuration tracks start in `NOT_STARTED`.
4. **Core Configuration Completion & Approval:** Org Admin completes Sections 1–5 (and any Core policy docs in Section 8), reviews the generated Blueprint, resolves `NEEDS_CLARIFICATION` / conflict items, and approves **Core Configuration** (`APPROVED` v1).
5. **Employee Invitations Unlocked:** Once `CORE` has an `APPROVED` version, `InvitationService.invite()` is permitted.
6. **Operational Configuration (Non-Blocking):** Org Admin completes Sections 6–7 and 9–10 (workflows, approvals, notifications, integrations) and approves **Operational Configuration** independently.

---

## 2. Configuration State Machine (Per Track: `CORE` and `OPERATIONAL`)

```mermaid
stateDiagram-v2
    [*] --> NOT_STARTED
    NOT_STARTED --> IN_PROGRESS: Save wizard draft or upload doc
    IN_PROGRESS --> PENDING_REVIEW: Generate Blueprint & submit for review
    PENDING_REVIEW --> CHANGES_REQUESTED: Request edits / flag clarifications
    CHANGES_REQUESTED --> IN_PROGRESS: Resume editing draft
    CHANGES_REQUESTED --> PENDING_REVIEW: Re-submit updated Blueprint
    PENDING_REVIEW --> APPROVED: Approve & publish immutable version
    APPROVED --> IN_PROGRESS: Create new draft version (vN+1)
```

| State | Meaning |
|---|---|
| `NOT_STARTED` | Initial state after org activation; no wizard answers saved yet. |
| `IN_PROGRESS` | Org Admin is editing questionnaire answers, uploading documents, or refining a draft version (`v1` or `vN+1`). |
| `PENDING_REVIEW` | Blueprint generated and submitted for final review; `CORE` items cannot have unresolved blocking clarifications. |
| `CHANGES_REQUESTED` | Reviewer/Admin marked items for correction or clarification before publishing. |
| `APPROVED` | Immutable snapshot published (`version = N`); active Core structures/roles materialized into runtime tables. |

---

## 3. Core vs. Operational Configuration Split

| Track | Included Sections / Blueprints | Blocks Employee Invitations? |
|---|---|---|
| **`CORE`** | Organization Profile, Organizational Structure (`BusinessUnit`, `Branch`, `Department`, `Team`), Employee & Designation Structure, Roles & Responsibilities, Permission & Access Scope Matrix, Core Policy Docs | **Yes** — `InvitationService.invite()` must require `hasApprovedCoreConfiguration(tenantId)` |
| **`OPERATIONAL`** | Business Process Catalog, Workflow & Approval Blueprint, Notifications & Integrations, Future Requirements | **No** — Employees can be invited and onboarded while Operational workflows are still being refined |

---

## 4. Employee Invitation Dependency & Existing `V2` Constraint (`OD-1`, `OD-5` — `PROPOSED FOR PRODUCT OWNER APPROVAL`)

- **Current Codebase Fact:** `InvitationService.invite()` (`V2`) currently requires `departmentId` (`NOT NULL` FK to `departments`) and `teamId` (`NOT NULL` FK to `teams`), and does not check any setup/configuration approval state.
- **Proposed Gate & Schema Clarification (Future Implementation):**
  1. `InvitationService.invite()` checks that `CORE` configuration is satisfied (`ADMIN_APPROVED` or `LEGACY_GRANDFATHERED` for pre-existing active tenants—never misrepresenting legacy tenants as having completed the Wizard).
  2. Because **PostgreSQL `NOT NULL` constraints cannot be conditionally relaxed by application validation**, a future additive migration must make `invitations.department_id` and `invitations.team_id` nullable where optional org structures require it.
  3. Backend validation enforces organization-specific assignment rules (`hasDepartments`, `hasTeams`), preserves FK and department/team relationship checks whenever non-null IDs are supplied, and never creates artificial `"General"` or `"Default"` units.

---

## 5. Configuration Versioning & Non-Expansion Guarantee (`OD-2`, `OD-5`, `OD-6` — `PROPOSED FOR PRODUCT OWNER APPROVAL`)

1. **Immutable Approved Versions & Provenance:**
   - Every `APPROVED` configuration creates an immutable `ConfigurationVersion` (`versionNumber = 1, 2, 3, ...`) storing the full JSON snapshot, `configurationOrigin` (`ADMIN_APPROVED` vs. `LEGACY_GRANDFATHERED`, distinct from `AI_PROPOSED` drafts), `approvedBy`, `approvedAt`, and `approvalNotes`.
   - Core approval (`OD-2`) requires prior review of all `AI_INFERRED` recommendations, resolution of mandatory clarifications and blocking conflicts, and review of role permissions and scopes.
2. **Draft-on-Edit:**
   - Modifying an already-approved configuration never mutates `v1` in place; it creates `v2` in `IN_PROGRESS` while `v1` remains the active published version until `v2` reaches `APPROVED`.
3. **Permission Impact Review & Immediate Revocation (`OD-6`):**
   - Review UI must display **added** and **removed** permissions separately per role.
   - Expanding privileges of existing users requires explicit confirmation—never silent expansion.
   - Approved permission revocations are enforced immediately by bumping `TenantUser.tokenVersion` and revoking active `RefreshToken` records (`IdentityUserService.revokeAllRefreshTokensForUser`), with `ROLE_PERMISSIONS_UPDATED` audit events.
4. **Auditability:**
   - Every state transition (`DISCOVERY_DRAFT_SAVED`, `BLUEPRINT_GENERATED`, `CONFIG_SUBMITTED_FOR_REVIEW`, `CONFIG_CHANGES_REQUESTED`, `CORE_CONFIG_APPROVED`, `OPERATIONAL_CONFIG_APPROVED`, `CONFIG_VERSION_PUBLISHED`, `ROLE_PERMISSIONS_UPDATED`) writes an immutable `AuditEvent` via `AuditService.recordTenantEvent(...)`.
