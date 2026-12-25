# 02 — Questionnaire Specification: Architecture Setup Wizard

**Status:** Design Specification (Not Implemented)  
**Target User:** Organization Admin (`SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN`)  
**Design Principle:** 100% industry-independent; every structural layer (departments, teams, business units, branches) is optional and driven by answers.

---

## Wizard Structure Overview

| # | Section | Configuration Track | Purpose |
|---|---|---|---|
| 1 | Organization Profile | `CORE` | Verify legal/operating identity, size, operating countries, and work calendar. |
| 2 | Organizational Structure | `CORE` | Determine which structural units exist (units, branches, departments, teams) and their hierarchy. |
| 3 | Employee & Designation Structure | `CORE` | Capture job titles/designations, employee categories, and reporting model (distinct from RBAC roles). |
| 4 | Roles & Responsibilities | `CORE` | Identify functional governance roles and authority boundaries. |
| 5 | Permissions & Access Control | `CORE` | Map roles to platform permission capabilities and attribute-based scope limits. |
| 6 | Business Processes & Requests | `OPERATIONAL` | Inventory request types, forms, and departmental/cross-functional handoffs. |
| 7 | Approval & Workflow Requirements | `OPERATIONAL` | Define sequential/parallel approvals, conditional routing, send-back, and SLA expectations. |
| 8 | Policy Documents & Compliance | `CORE` / `OPERATIONAL` | Collect org charts, HR policies, SOPs, and approval matrices for AI extraction. |
| 9 | Notifications & Integrations | `OPERATIONAL` | Configure email/in-app preferences, escalation channels, and external integration needs. |
| 10 | Future Requirements | `OPERATIONAL` | Capture planned scaling, multi-region, or automation goals without blocking go-live. |

---

## Section 1 — Organization Profile (`CORE`)
- **Business Purpose:** Establish baseline operating context (scale, timezones, workdays) without assuming industry conventions.
- **Questions:**
  - `org_operating_model` (Single-select, Required): `Single-site`, `Multi-site / Multi-branch`, `Remote-first`, `Hybrid`.
  - `org_headcount_band` (Single-select, Required): `1–25`, `26–100`, `101–500`, `501–2000`, `2000+`.
  - `org_primary_industry_description` (Free text, Optional, max 500 chars): Organization's own description of what it does (never mapped to hardcoded templates).
  - `org_working_days` (Multi-select, Required): `MON`..`SUN`.
  - `org_work_hours` (Time range, Required): e.g., `09:00–18:00` + primary `timezone` (pre-filled from `organizations.timezone`).
- **Validation & Dependencies:** Working days ≥ 1; end time > start time.
- **Expected Output:** Baseline `Organization Profile` & SLA calendar defaults.

## Section 2 — Organizational Structure (`CORE`)
- **Business Purpose:** Discover whether the organization uses Business Units, Branches/Locations, Departments, and/or Teams—supporting flat organizations cleanly.
- **Questions:**
  - `struct_has_business_units` (Boolean, Required): Does the organization divide operations into Business Units / Divisions?
    - *Conditional (`true`):* `struct_business_units` (Repeatable tag/table: `name`, `code`, `description`, min 1).
  - `struct_has_branches` (Boolean, Required): Does the organization operate across multiple physical branches/locations?
    - *Conditional (`true`):* `struct_branches` (Repeatable table: `name`, `country`, `city`, `timezone`, min 1).
  - `struct_has_departments` (Boolean, Required): Does the organization organize work into Departments?
    - *Conditional (`true`):* `struct_departments` (Repeatable table: `name`, `parentUnitOrBranch?`, `purpose`, min 1).
  - `struct_has_teams` (Boolean, Required): Are there sub-teams inside departments (or standalone teams if no departments)?
    - *Conditional (`true`):* `struct_teams` (Repeatable table: `name`, `parentDepartmentName?`, min 1).
  - `struct_hierarchy_depth` (Single-select, Required): `Flat (No hierarchy)`, `2-tier (Org -> Dept/Team)`, `3-tier (Org -> Unit/Branch -> Dept -> Team)`, `Matrix (Cross-functional)`.
- **Dependencies:** If `struct_has_departments == false` and `struct_has_teams == false`, Team/Department-scoped questions in Sections 3–5 adapt to Organization-wide or Branch/Unit scope.
- **Expected Output:** **Organization Structure Blueprint** & **Department and Team Blueprint**.

## Section 3 — Employee & Designation Structure (`CORE`)
- **Business Purpose:** Collect job titles/designations and employment categories while enforcing that **Designation ≠ Authorization Role**.
- **Questions:**
  - `emp_categories` (Multi-select + custom tags, Required): e.g., `Full-Time`, `Part-Time`, `Contractor`, `Intern`, `Visiting/External`.
  - `emp_designations` (Repeatable table, Required if headcount > 1, min 1): `title` (e.g., "Senior Nurse", "Backend Engineer", "Line Supervisor"), `category`, `defaultDepartmentOrUnit?`, `isPeopleManager` (boolean).
  - `emp_multi_unit_membership` (Boolean, Required): Can one employee belong to multiple departments/teams simultaneously? *(Note: current FlowNexus Phase 2 `TenantUser` supports 1 primary dept + 1 primary team; `true` flags a gap/clarification).*
  - `emp_reporting_line_type` (Single-select, Required): `Direct Manager`, `Department Head`, `Matrix (Functional + Project)`, `None / Self-managed`.
- **Expected Output:** **Employee and Designation Blueprint** (separate from `roles`).

## Section 4 — Roles & Responsibilities (`CORE`)
- **Business Purpose:** Identify governance and operational **authorization roles** needed across the tenant.
- **Questions:**
  - `roles_use_default_only` (Boolean, Required): Will you start with FlowNexus standard roles (`Organization Admin`, `Department Manager`, `Employee`) or define custom roles?
  - `roles_custom_list` (Repeatable table, Conditional if `roles_use_default_only == false`, min 1):
    - `roleName` (string, required, max 80)
    - `suggestedCode` (auto-slugified `ROLE_...`, cannot start with `ROLE_PLATFORM_` or collide with reserved system codes)
    - `responsibilitySummary` (text, required)
    - `canManageOtherUsers` (boolean)
    - `canApproveRequests` (boolean)
  - `roles_admin_delegation_policy` (Single-select, Required): `Only Organization Admin manages roles & users`, `Selected custom roles may manage users within their scope`.
- **Expected Output:** **Roles and Responsibilities Blueprint**.

## Section 5 — Permissions & Access Control (`CORE`)
- **Business Purpose:** Map each role from Section 4 to platform-controlled capabilities and attribute-based **Authorization Scopes**.
- **Questions:**
  - `perm_role_capability_matrix` (Matrix per role, Required): Checkboxes mapped strictly to platform-controlled capability groups (`ORG_SETTINGS_READ`, `ORG_EMPLOYEE_MANAGE`, `DEPT_EMPLOYEE_MANAGE`, `TASK_REASSIGN`, `WORKFLOW_EXECUTE`, `RBAC_ROLE_MANAGE`, plus future workflow-authoring/audit capabilities).
  - `perm_scope_per_role` (Single-select per role, Required): `Organization-wide`, `Assigned Department(s) only`, `Assigned Team(s) only`, `Assigned Branch/Unit only`, `Self-only`.
  - `perm_dept_manager_isolation` (Boolean, Required, default `true`): Restrict managers to viewing/managing only employees and queues in their own authorized scope?
  - `perm_sensitive_data_visibility` (Multi-select, Optional): Which roles may view attachments, audit logs, or billing/subscription details?
- **Validation:** Non-admin roles cannot select `RBAC_ROLE_MANAGE` unless explicitly flagged for secondary review.
- **Expected Output:** **Permission and Access Scope Matrix**.

## Section 6 — Business Processes & Requests (`OPERATIONAL`)
- **Business Purpose:** Catalog the recurring business requests and workflows the organization wants to automate.
- **Questions:**
  - `proc_catalog` (Repeatable table, Required for Operational, min 1):
    - `processName` (string, required)
    - `initiatingScope` (who can submit: `Any Employee`, `Specific Department/Role`)
    - `owningDepartmentOrRole` (string)
    - `requiredFormFields` (list of `{ label, fieldType: text|number|amount|date|dropdown|file_upload, required }`)
    - `requiresAttachments` (boolean)
- **Expected Output:** **Business Process Catalog**.

## Section 7 — Approval & Workflow Requirements (`OPERATIONAL`)
- **Business Purpose:** Capture routing, approval, rejection, send-back, and SLA rules per process from Section 6.
- **Questions (per process or default policy):**
  - `wf_approval_pattern` (Single-select, Required): `Single-step`, `Multi-step Sequential`, `Conditional Branching`, `Parallel Split & ALL Join`, `No approval (Auto-complete)`.
  - `wf_conditional_rules` (Repeatable, Conditional if `Conditional Branching`): `fieldKey`, `operator` (`>`, `>=`, `<`, `<=`, `==`, `!=`), `threshold`, `targetRoleOrDept`.
  - `wf_allow_send_back` (Boolean, Required): Can approvers send requests back for correction while keeping SLA running?
  - `wf_rejection_requires_reason` (Boolean, Required, default `true`).
  - `wf_sla_target_hours` (Integer `1..720`, Optional) & `wf_sla_reminder_hours` (Integer `< sla_target_hours`, Optional).
- **Expected Output:** **Workflow and Approval Blueprint**.

## Section 8 — Policy Documents & Compliance (`CORE` / `OPERATIONAL`)
- **Business Purpose:** Collect authoritative organizational documents for AI extraction and conflict detection.
- **Questions:**
  - `doc_uploads` (Multi-file upload, Optional): `file`, `documentType` (`ORG_CHART`, `HR_POLICY`, `DEPT_POLICY`, `AUTH_MATRIX`, `SOP`, `APPROVAL_POLICY`, `OTHER`), `notes`.
    - Validation: Allowed MIME (`application/pdf`, `application/vnd.openxmlformats-officedocument.wordprocessingml.document`, `text/csv`, `image/png`, `image/jpeg`), max 10 MB per file.
  - `doc_compliance_frameworks` (Multi-select + custom, Optional): e.g., `ISO 9001`, `SOC 2`, `HIPAA`, `GDPR`, `Internal Audit`, `None`.
  - `doc_audit_retention_note` (Text, Optional).
- **Expected Output:** **Policy Document Register** + extraction inputs for AI.

## Section 9 — Notifications & Integrations (`OPERATIONAL`)
- **Business Purpose:** Define operational alerting and external integration needs.
- **Questions:**
  - `notif_channels` (Multi-select, Required): `In-App`, `Email (SMTP)`, `Webhook (Future)`.
  - `notif_events` (Multi-select, Required): `Task Assigned`, `SLA Reminder`, `SLA Breached`, `Request Approved/Rejected`, `Org Suspension/Support Access`.
  - `int_external_systems` (Multi-select + custom, Optional): `HRIS`, `ERP`, `Accounting`, `SSO / IdP`, `Document Storage`, `None`.
- **Expected Output:** Operational Notification & Integration notes in Blueprint.

## Section 10 — Future Requirements (`OPERATIONAL`)
- **Business Purpose:** Capture upcoming needs without blocking initial setup.
- **Questions:**
  - `future_planned_expansions` (Text, Optional): New branches, subsidiaries, or workflows planned in 6–12 months.
  - `future_automation_wishlist` (Text, Optional).
- **Expected Output:** Roadmap / deferred items in Blueprint.

---

## Cross-Industry Example Answers

| Question | Scenario A: Electronics Manufacturing | Scenario B: IT Software Company | Scenario C: Hospital |
|---|---|---|---|
| `struct_has_branches` | `true` (Plant 1, Warehouse) | `false` (Remote-first / HQ) | `true` (Main Hospital, Outpatient Clinic) |
| `struct_departments` | Production, Quality Control, Procurement, Finance, HR | Engineering, QA, DevOps, Finance, HR | Medical, Nursing, Pharmacy, Laboratory, Administration, Finance |
| `struct_teams` | Assembly Team, Packaging Team (under Production) | Backend, Frontend (under Engineering) | ICU Nursing, Ward Nursing (under Nursing) |
| `emp_designations` | Line Operator, QC Inspector, Plant Manager | Software Engineer, Tech Lead, SRE | Attending Physician, Charge Nurse, Pharmacist |
| `roles_custom_list` | `ROLE_QC_APPROVER`, `ROLE_PROCUREMENT_LEAD` | `ROLE_TECH_LEAD`, `ROLE_RELEASE_MANAGER` | `ROLE_CHIEF_MEDICAL_OFFICER`, `ROLE_PHARMACY_LEAD` |
| `proc_catalog` | Raw Material Purchase, QC Defect Disposition | Production Deploy Approval, Cloud Budget Request | Controlled Drug Requisition, Lab Equipment Calibration |
