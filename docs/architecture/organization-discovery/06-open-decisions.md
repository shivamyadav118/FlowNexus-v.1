# 06 — Open Decisions & Technical Clarifications

**Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL` (Not Finally Approved)  
**Scope:** Design-only clarifications for Organization Architecture Discovery (`OD-1` through `OD-6`). No code, migrations, APIs, or configuration have been modified.

---

## Decision Matrix (Proposed for Product Owner Approval)

| ID | Topic | Proposed Decision | Status |
|---|---|---|---|
| **OD-1** | Departmentless Organizations | Revised Option A (Nullable FKs in future migration + backend org-specific enforcement) | `PROPOSED FOR PRODUCT OWNER APPROVAL` |
| **OD-2** | Approval Authority | Option A (Designated Organization Admin approval after mandatory review gates) | `PROPOSED FOR PRODUCT OWNER APPROVAL` |
| **OD-3** | AI Execution & Fallback | Option A + Safeguards (Async `BlueprintAnalyzer` job lifecycle + `RULE_BASED_FALLBACK` labelling) | `PROPOSED FOR PRODUCT OWNER APPROVAL` |
| **OD-4** | Multi-Unit Membership | Option A (Single primary dept/team in v1 + explicit Admin acknowledgment) | `PROPOSED FOR PRODUCT OWNER APPROVAL` |
| **OD-5** | Legacy Organizations | Revised Option A (`ADMIN_APPROVED` vs. `LEGACY_GRANDFATHERED` vs. `AI_PROPOSED`) | `PROPOSED FOR PRODUCT OWNER APPROVAL` |
| **OD-6** | Permission Changes | Revised Option A (Added/Removed diff, explicit expansion confirmation, immediate revocation & session invalidation) | `PROPOSED FOR PRODUCT OWNER APPROVAL` |

---

## OD-1 — Departmentless Organizations (Revised Option A)

- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Context:** In `V2__phase2_organization_invitations_membership.sql`, `invitations.department_id` and `invitations.team_id` are `NOT NULL` foreign keys, and `InvitationService.invite()` requires both. However, Section 2 of the Architecture Setup Wizard allows organizations with `struct_has_departments = false` or `struct_has_teams = false`.
- **Technical Clarification:**
  1. **PostgreSQL `NOT NULL` constraints cannot be conditionally relaxed through application-level validation.** If a column is `NOT NULL` in PostgreSQL, any `INSERT` with `NULL` fails at the database layer regardless of Java validation.
  2. A future additive Flyway migration must make `invitations.department_id` and `invitations.team_id` (and `membership_history` if applicable) **nullable** where optional organization structures require it.
  3. **Backend enforcement:** `InvitationService.invite()` will enforce organization-specific assignment requirements based on the tenant's approved Core Configuration (`hasDepartments`, `hasTeams`):
     - If `hasDepartments = true`, `departmentId` is mandatory and must belong to `tenantId`.
     - If `hasTeams = true`, `teamId` is mandatory and must belong to the specified `departmentId` (and `tenantId`).
     - If `hasDepartments = false` / `hasTeams = false`, `NULL` is permitted.
  4. **Preserve integrity:** Existing foreign keys to `departments(id)` and `teams(id)` and department/team parent-child relationship validation remain strictly enforced whenever non-null IDs are supplied.
  5. **No artificial units:** FlowNexus must **not** create artificial `"General"` departments or `"Default"` teams.

---

## OD-2 — Approval Authority (Option A)

- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Decision:** The single designated Organization Admin (`ROLE_TENANT_ORG_ADMIN`) may approve Core Configuration (`PENDING_REVIEW -> APPROVED`) to avoid onboarding deadlock on newly activated organizations that have only one admin.
- **Mandatory Pre-Approval Gates:** Approval is permitted only after the Organization Admin completes:
  1. Reviewing all `AI_INFERRED` recommendations.
  2. Resolving all mandatory `NEEDS_CLARIFICATION` items.
  3. Resolving all blocking items in the **Conflicts and Clarification Report**.
  4. Reviewing all proposed role permissions and authorization scopes.
- **Auditability:** Every approval must record an immutable `AuditEvent` (`CORE_CONFIG_APPROVED` / `OPERATIONAL_CONFIG_APPROVED`) capturing `actorId`, `tenantId`, `versionNumber`, timestamp, and approval notes.

---

## OD-3 — AI Execution & Safeguards (Option A + Safeguards)

- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Decision:** Use a provider-agnostic `BlueprintAnalyzer` interface with asynchronous job execution and a deterministic fallback.
- **Required Safeguards:**
  1. **Provider-agnostic interface:** `BlueprintAnalyzer` decouples discovery orchestration from any specific LLM vendor.
  2. **Asynchronous job states:** `PENDING` → `PROCESSING` → `COMPLETED` | `FAILED` | `CANCELLED`.
  3. **Retry & duplicate-submission handling:** Job creation supports idempotency keys / active-job deduplication per `(tenantId, discoverySessionId)` so repeated clicks do not spawn duplicate analysis jobs; failed jobs support bounded retry.
  4. **Strict schema validation:** Analyzer output must pass JSON schema validation and platform `permissions` allowlist validation before persistence; invalid payloads transition the job to `FAILED` without partial blueprint writes.
  5. **Document parsing security:** Uploaded documents are treated as untrusted input—MIME/size validated, malware-scanned (`CLEAN`), extracted in isolated text buffers, and wrapped in data-only delimiters against prompt injection.
  6. **Honest fallback labelling:** When no external AI provider is configured or fallback mode runs, the output must be explicitly labelled **`RULE_BASED_FALLBACK`** (deterministic rule-based output), **never** labelled `AI_INFERRED` or AI-generated.

---

## OD-4 — Multi-Unit Membership (Option A for Initial Implementation)

- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Decision:** Retain single primary department/team modeling for initial implementation and defer many-to-many memberships to a future phase.
- **Explicit Scope & Constraints:**
  1. **Current limitation documented:** `TenantUser` (`V1`/`V2`) currently supports only one `primary_department_id` and one `primary_team_id`.
  2. **Future capability:** Multi-department and multi-team membership (`tenant_user_memberships`) is explicitly deferred to a future phase; unsupported multi-unit capabilities must **not** be claimed as implemented.
  3. **Model separation:** Keep organizational membership modeling (`primary_department_id`, `primary_team_id`, `membership_history`) strictly separate from authorization role assignment modeling (`tenant_user_roles`).
  4. **Admin acknowledgment:** When `emp_multi_unit_membership = true` is answered as a mandatory organization requirement, the Blueprint flags the current single-unit limitation and requires explicit Organization Admin acknowledgment before Core approval.

---

## OD-5 — Legacy Organizations (Revised Option A)

- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Decision:** Preserve existing active organizations' employee invitation behavior via a safe backfill without falsely claiming they completed the Architecture Setup Wizard.
- **Required Provenance & Classification Distinction:**
  - `ADMIN_APPROVED`: Core/Operational configuration completed via Setup Wizard and explicitly approved by the Organization Admin.
  - `LEGACY_GRANDFATHERED`: Pre-existing `ACTIVE` organizations upgraded from `V1`–`V13` that already have departments or users, exempted from the new Setup Wizard invitation gate until they opt into creating a new Wizard version.
  - `AI_PROPOSED`: Draft recommendations generated by `BlueprintAnalyzer` (not yet `ADMIN_APPROVED`).
- **Backfill & Audit Requirements:**
  - Safe backfill criteria: apply `LEGACY_GRANDFATHERED` **only** to `status = 'ACTIVE'` organizations created before the Discovery migration that already have existing `departments` or `tenant_users`. Never backfill `PENDING_ACTIVATION` organizations.
  - Record migration provenance (`source = 'MIGRATION_BACKFILL'`, `configurationOrigin = 'LEGACY_GRANDFATHERED'`) and emit corresponding audit records so compliance reports never misrepresent legacy organizations as having completed the Setup Wizard.

---

## OD-6 — Permission Changes & Versioning (Revised Option A)

- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Decision:** Publishing a new Configuration Version (`vN+1`) that modifies custom role permissions requires explicit impact review and immediate enforcement of revocations.
- **Required Controls:**
  1. **Explicit permission impact review:** The review UI must display **added permissions** and **removed permissions** separately per role, alongside the count of affected existing users.
  2. **Confirmation before privilege expansion:** Expanding privileges of existing users (especially `RBAC_ROLE_MANAGE` or `ORG_EMPLOYEE_MANAGE`) requires explicit Organization Admin confirmation—never silent expansion.
  3. **Immediate enforcement of revocations:** Approved permission revocations take effect immediately.
  4. **Session & refresh-token invalidation:** Upon publishing approved role permission changes, affected users must have `TenantUser.bumpTokenVersion()` executed and active `RefreshToken` records revoked (`IdentityUserService.revokeAllRefreshTokensForUser`) so stale access/refresh tokens cannot retain revoked permissions.
  5. **Audit logging:** Record `AuditEvent` entries (`ROLE_PERMISSIONS_UPDATED`, `CONFIG_VERSION_PUBLISHED`) detailing the role, added/removed permission codes, actor, and version.
