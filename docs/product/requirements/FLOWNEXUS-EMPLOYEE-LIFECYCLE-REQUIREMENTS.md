# FlowNexus — Employee Lifecycle Requirements (Apex Electricals)

- **Document:** `docs/product/requirements/FLOWNEXUS-EMPLOYEE-LIFECYCLE-REQUIREMENTS.md`
- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`
- **Date:** 2026-12-26

---

## 1. End-to-End Employee Lifecycle

| Stage | Current FlowNexus Behavior (Verified) | Apex Electricals Requirement / Gap |
|---|---|---|
| **1. Invitation** | Requires Core Config `APPROVED`; Org Admin / scoped Dept Manager invites with Dept, Team, Role, optional Designation; `SmtpInvitationEmailSender` sends `/accept-invitation?token=...` | **Implemented** (live Chrome E2E verified for `inviteEmployee` + `/accept-invitation`!). |
| **2. Email Verification & User ID** | Employee sets own password on `/accept-invitation` (inviter never knows password); `TenantUser` created `ACTIVE`, `emailVerified = true`, unique `USR-...` `userCode` generated | **Implemented** (minor P2 UX gap: display `userCode` directly on `/accept-invitation` success card). |
| **3. Dept, Team & Designation Assignment** | `primary_department_id`, `primary_team_id`, `designation_id` set atomically; `membership_history` & `employee_designation_history` opened | **Implemented** (`V2`, `V17`, `V18`). |
| **4. Role & Permission Assignment** | Explicit `TenantUserRole` + `TenantUserRoleScope` assignment (`RbacController`) | **Implemented** (missing role revocation & user-role edit UI). |
| **5. Deactivation** | `EmployeeLifecycleService.deactivate` bumps `tokenVersion`, revokes refresh tokens, closes `membership_history` | **Implemented** (`Phase2`, `Phase10`). |
| **6. Replacement** | Old employee deactivated; new replacement invited and receives a **brand-new `USR-...` User ID** and new `TenantUser.id`; may be assigned the same reusable `ACTIVE` designation | **Implemented** (old employee's `WorkflowInstance`, `WorkflowTask`, `AuditEvent`, and `EmployeeDesignationHistory` remain immutable and never transferred). |
| **7. Reactivation** | `EmployeeLifecycleService.reactivate` requires verified identity challenge, preserves original `USR-...` User ID, does **not** auto-restore old roles/scopes, handles archived/disabled designations (`Phase C`) | **Implemented** (`PhaseC`, `PostgresV16`). |
| **8. Department Transfer** | *Not implemented* (no transfer API/UI for active employees) | **Proposed (LLD-03):** Atomic transfer updating `primary_department_id`/`primary_team_id`, closing/opening `membership_history`, and **automatically revoking old non-org scoped role grants (`OS-DEC-06`)**. |
