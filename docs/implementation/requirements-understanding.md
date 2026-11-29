# Flow Nexus — Requirements Understanding (v0.1 Baseline)

Source of truth for product behavior: **Flow Nexus High-Level & Detailed System Design (HLD + LLD / SLD) Draft v0.1** (14 pages).  
Source of truth for execution sequence: **Flow Nexus Kiro IDE Implementation Plan v0.1** (14 pages).

---

## 1. Confirmed Product Behavior

### 1.1 Roles & Scope
- **Hybrid RBAC**: Predefined platform/tenant roles plus tenant custom roles.
- **Platform Super Admin**: Separate platform identity scope (`PLATFORM` principal/authorities), distinct from tenant roles/permissions. Tenant permissions must never inherit platform permissions.
  - Can provision, activate, suspend, and monitor organizations, view platform health, and view cross-organization billing summary.
  - Normal platform operations must **not** expose customer workflow content.
  - Platform-admin bootstrap credentials must come from secure deployment configuration, never source code or migrations.
- **Organization Admin**: Manages the whole organization — all departments, teams, employees, invitations, organization settings (business calendar, time zone, SLA/reminder/escalation limits, in-app/email notification channels), workflows across the org, organization billing view, and per-instance review/resume after org reactivation.
- **Department Manager**: Scoped strictly to their own department. Manages teams and employees in their department, cannot grant authority outside their department, can edit/archive department workflows, receives escalation alerts for unclaimed/overdue tasks in their department, and can reassign tasks or send work back.
- **Employee**: Belongs to one department and one team. Can create and publish workflows for their starting department (without a manager approval gate), save/edit/submit drafts, claim eligible role-queue tasks in their department, act on assigned tasks/approvals, and edit submitted requests only after Send Back.

### 1.2 Tenant Boundaries & Security
- Organizations are separate tenants.
- **Server-derived tenant scope**: `tenant_id` is derived from authenticated identity/session and active organization membership — never trusted from a browser-supplied `tenant_id` in request payloads or query parameters.
- Tenant switching (if supported) requires explicit authorized context.
- Every tenant-owned row carries `tenant_id` directly or is reachable through a tenant-owned parent with enforced tenant predicates (composite uniqueness e.g. `(tenant_id, normalized_email)`).
- Tenant isolation must hold across REST APIs, database queries (no fetch-then-filter across tenants; consistent non-disclosing 404/403 policy), background jobs/outbox/Kafka consumers (recheck entity scope & idempotency), notifications, dashboards, and attachment access.
- Server-side authorization is enforced on every sensitive operation; hiding UI actions is not authorization.
- Task actions must be authorized against current claimant/eligible role and workflow node policy (a broad `TASK_COMPLETE` permission alone is insufficient).

### 1.3 Organization Structure & People Lifecycle
- Hierarchy: `Organization > Department > Team > Employee` (no fixed department names or industry-specific workflows; all names are tenant-defined).
- **Single-membership rule**: Each employee belongs to **one** department and **one** team (where each team belongs to one department). Membership history (`valid_from`, `valid_to`, `changed_by`) is retained for historical workflow/audit rendering.
- **Archive**: Archived departments and teams are unavailable for new routing while preserving history. Active work in an archived scope must be completed or reassigned before archive is finalized.
- **Invitations**: Use an organization-configured expiry; single-use acceptance; expired invitations fail safely and can be reissued by an authorized manager.
- **Employee Deactivation / Reactivation**:
  - Allowed to Organization Admin (org-wide) and Department Manager (own department only).
  - Deactivation disables login, revokes app sessions/tokens, excludes from future routing/assignment eligibility, surfaces open tasks/approvals for bulk reassignment, and preserves history/audit.
  - Reactivation uses the same scoped authority and restores the prior department/team/role unless an admin changed the assignment.

### 1.4 Workflow Authoring & Versioning
- **Authoring**: Any employee may create and publish a workflow for their starting department without a manager approval gate. Creator and Department Manager can edit/archive department workflows; Organization Admin has org-wide authority.
- **Destination targeting**: Creator chooses destination **department(s)** and a **workflow role queue** per phase — **not** a destination team and **not** an individual employee assignee.
- **Node types**: `START`, `FORM/HUMAN_TASK`, `APPROVAL`, `CONDITION`, `PARALLEL_SPLIT`, `JOIN`, `END`.
- **Form schema**: Supports `text`, `number/amount`, `date`, `dropdown`, and `file upload` fields; creator can mark fields required, configure labels/help text, validation constraints, and default values.
- **Immutability**: Published workflow versions are immutable. Editing a published definition creates a new draft version. Validation runs before publication. New runs pin the latest published version at submission time; in-flight runs remain bound to their starting version.

### 1.5 Workflow Runtime Lifecycle, Routing & Joins
- **Runtime States**: `DRAFT`, `RUNNING`, `WAITING_FOR_CLAIMS`, `WAITING_FOR_APPROVALS`, `RETURNED_FOR_CHANGES`, `PAUSED_ORG_SUSPENDED`, `COMPLETED`, terminal `REJECTED` / `CANCELLED` / `EXPIRED`.
- **Draft & Submit**:
  - Requester can save, reopen, edit, and submit a draft.
  - Submission validates required fields/permissions, pins the published workflow version, snapshots form data, creates the instance and first task(s), calculates SLA deadlines, and commits with an outbox event.
  - Once submitted and under approval, the request is locked to the requester (edits allowed only after Send Back).
- **Role Queues & Claim**:
  - Phase tasks are created with `status=QUEUED` for `(tenant_id, instance_id, phase/node, target_department, target_workflow_role)`.
  - Eligible employees in that department/role are notified; claim uses an atomic compare-and-set (`QUEUED -> CLAIMED`); first valid claimant wins, others receive conflict/queue refresh.
  - Authorized Department Manager can reassign claimed tasks to an active eligible employee while preserving original claimant and reassignment audit.
- **Conditional Routing**: `CONDITION` nodes evaluate typed form/instance fields via a safe expression evaluator (allowlisted operators and field paths; no arbitrary code or SQL). Single-choice follows one path; multi-department split creates parallel branch tokens.
- **Parallel Branches & Joins**:
  - Multi-department parallel split creates branch tokens with durable **branch lineage IDs**.
  - An `ALL` join waits until every branch token created by that split reaches the join (or an explicitly defined terminal outcome). Never consume an arbitrary remaining token.
  - Branch and join decisions must be idempotent, transactionally recorded (with row versioning/locking), and safe against duplicate/out-of-order events.

### 1.6 Approval, Rejection, Cancellation & Send Back
- **Approvals**: Designated approvers receive the approval in parallel and may act in any order. **All** must approve to advance.
- **Rejection**: Any approver rejection **immediately** terminates the entire instance as `REJECTED` (closing other open branch tasks as no-longer-actionable with an audit event). Rejection is final and cannot be resubmitted as the same request. Requires at least one of: predefined rejection reason **OR** written explanation.
- **Cancellation**: Separate from rejection. Allowed actor roles are configurable per workflow/phase policy. Always requires **both** a predefined cancellation category **AND** a written explanation.
- **Send Back**: Current assignee/approver or Department Manager can return work to the prior phase/requester. Requester may edit only after Send Back (only returned request fields per LLD 6.3). **SLA clock continues** while corrections are made.

### 1.7 SLA, Calendars & Escalation
- Organization Admin configures working calendar/time zone and allowed SLA/reminder/escalation limits.
- Workflow creators configure per-phase target duration, pre-deadline reminders, and escalation timing within Organization Admin limits.
- **Unclaimed queue work**: Notify eligible role queue on handoff; if unclaimed past SLA threshold, escalate/notify Department Manager.
- **Claimed task**: Notify assignee first when approaching/overdue, then notify Department Manager according to configured sequence.
- **Parallel approvals**: Reminders target only still-pending approvers.
- **Send Back & Org Suspension**: SLA clocks **continue** during Send Back correction and during organization suspension.

### 1.8 Notifications & Audit
- **Notifications**: Organization Admin configures in-app and email channels. On handoff, notify destination role queue. Requesters receive **final** approve/reject/cancel/completion updates (not every internal phase event).
- **Transactional Outbox**: Business state and outbox event commit in the same PostgreSQL transaction; Kafka consumers are idempotent.
- **Audit**: Append-only, tenant-scoped audit records storing actor, role, tenant, organization, entity, action, timestamp, correlation ID, source, and structured reason when required. Covers workflow publication/version changes, claims, assignments, handoffs, approvals, rejects, cancels, send-backs, attachments, deactivation/reactivation, suspension/resume, and support-session access.

### 1.9 Attachments
- Stored in **private object storage** (keys include tenant namespace); short-lived signed URLs issued only after server-side authorization; never expose raw storage credentials.
- Database metadata: `tenant_id`, `workflow_instance_id`, `phase/node`, `uploader`, `content_hash`, `original_filename`, `content_type`, `byte_size`, `scan_status`, `created_at`, `retention_state`.
- **Visibility**: Limited to requester, departments/nodes participating in that workflow instance, and authorized Organization Admins. Unrelated tenants/departments cannot access.
- Upload/download/delete are audited; files are validated and scanned for malware.

### 1.10 Organization Suspension & Reactivation
- **Suspension**: Sets org status `SUSPENDED`; blocks all organization logins and existing authenticated requests/API access; rejects new workflow starts; pauses in-progress workflow execution (`PAUSED_ORG_SUSPENDED`); **keeps SLA timers active**; preserves all data.
- **Reactivation**: Sets org status `ACTIVE`; **does not auto-resume** instances. Shows paused/overdue/expired runs to Organization Admin. Admin reviews and resumes eligible runs individually. Expired runs cannot resume and must start as new instances linked to the old history.

### 1.11 Controlled Support Access
- **Normal Support**: No standing tenant-content access. Support request specifies org, ticket/reason, scope, and approver. Organization Admin approves. Session is tenant-scoped, time-bounded, read-only by default (write/export requires separate explicit authorization), and audited.
- **Emergency Support**: One Super Admin may activate without a second Super Admin approval. Requires an incident record, scoped/time-bounded access, notifications/logging, and mandatory post-incident audit review.
- Support audit visibility is available to Organization Admin; platform audit views use a separate platform permission.

### 1.12 Billing (Organization-Level Only)
- Consolidated at **organization level**; individual employees are **never** billed.
- Organization Admin sees their organization's billing; Super Admin sees all organizations.
- Do **not** invent prices or mark invited, pending, inactive, or unconfirmed accounts chargeable.

---

## 2. Architecture Recommendations (Unconfirmed / Implementation Guidance)

- **Modular Monolith**: Single repository with `apps/api` (Java 21 / Spring Boot 3.3.2 modular monolith) and `apps/web` (React 18 + TypeScript/Vite, TanStack Query, Zustand, Axios, XYFlow), plus `contracts/openapi/`, `infra/`, `docs/`, `scripts/`.
- **Persistence & Infra**: PostgreSQL + Flyway (system of record), Redis (short-lived cache/locks), Kafka + transactional outbox (async events), private object storage (attachments), email provider.
- **Module Ownership**: Strict module boundaries (`platform`, `identity`, `organization`, `workflowdefinition`, `workflowruntime`, `assignment`, `approval`, `sla`, `attachments`, `notifications`, `billing`, `audit`, `sharedkernel`) with `api/`, `application/`, `domain/`, `infrastructure/` layers and architecture-boundary tests.
- *Note*: HLD Section 13.6 explicitly states the folder tree is a design target, not a mandate to rebuild if a sound structure exists. Since `e:\Nexora v.1` is currently empty, this target layout is the natural greenfield starting point once confirmed.

---

## 3. Future / Deferred Scope (Do Not Implement in Current Phases)

- AI analysis of request attachments.
- AI-assisted workflow generation (future adapter seam only; must never auto-publish or execute).
- AI provider/model selection, prompt design, token pricing, and AI cost allocation.
- Detailed active-user metering, bot-run metering (1 full workflow instance = 1 run), and commercial rate calculations.
- Unconfirmed tax, payment processor, proration, credit, and invoice policies.

---

## 4. Open Decisions Requiring Product / Architecture Confirmation

These items are explicitly marked open in HLD/LLD Section 11 and must **not** be silently decided where they affect security, data loss, billing liability, or workflow state semantics:

1. **Send-back role policy**: Confirmed that current assignee/approver and Department Manager may send back; open whether workflow creators can narrow this further.
2. **Form validation / branch language**: Exact supported operators, date/amount formats, conditional field visibility, default path, and behavior when no route matches.
3. **Attachment controls**: Exact file size/type limits, allowed MIME types, retention period, encryption-key policy, malware-scan provider, and storage-region policy.
4. **Reject reason UI**: Whether predefined rejection reasons are org-wide or per-workflow.
5. **Cancellation policies**: Exact default allowed roles per phase and any emergency cancel privileges.
6. **SLA policy details**: Exact rules for working calendars, holidays, time zones, min/max limits, and how time changes after reassignment.
7. **Support access**: Duration cap, data scope presets, write/export gate, alert recipients, and audit reviewer role.
8. **Notification preferences**: Delivery preferences and critical-message override rules.
9. **Non-functional targets**: Expected tenant/user/workflow scale, availability, latency, backup RPO/RTO, retention, and compliance targets.
10. **Token / CSRF policy**: Short-lived access token policy and CSRF strategy if cookies are used.
11. **Billing commercial model**: Rate/plan configuration supplied by product owners (required before Phase 8).
