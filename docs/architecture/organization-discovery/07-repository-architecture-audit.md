# 07 — Repository Architecture Audit (Phase A)

**Audit Type:** Strictly Read-Only Repository Audit  
**Baseline:** Java 21 / Spring Boot 3.3.5 (`apps/api`), React 18 / TypeScript / Vite (`apps/web`), Flyway `V1`–`V13`  
**Verdict:** **PARTIALLY_SUPPORTED (Ready for incremental extension; several structural, scope, and async/storage gaps must be addressed first)**

---

## 1. Executive Summary

FlowNexus is a clean, ArchUnit-enforced modular monolith (`ModuleBoundaryTest`) with strong tenant isolation (`TenantContext`, `JwtAuthenticationFilter`), Hybrid RBAC (`Role`, `Permission`, `RolePermission`, `TenantUserRole`, `V9`–`V11`), Organization Provisioning & Activation (`V12`, `PlatformOrganizationService`), and Email Verification (`V13`, `EmailVerificationService`).

However, auditing against the **Dynamic Organization Architecture & Authorization** requirements reveals clear gaps:
1. **Departments & Teams are dynamic (`SUPPORTED`), but Flat/Optional Structures are blocked (`CONFLICT`):** `invitations.department_id`, `invitations.team_id`, `membership_history.department_id`, and `membership_history.team_id` (`V2`) are `NOT NULL`, and `BusinessUnit`, `Branch`, `Location`, `DepartmentHead`, `TeamLead`, and `Designation` do not exist.
2. **Department Relationships vs. Workflow Routing (`NOT_SUPPORTED` for org relationships):** `workflow_phases` and `workflow_conditions` (`V3`–`V5`) model workflow routing, conditional branches, and parallel joins, but there is no independent model for organizational department relationships/dependencies.
3. **Authorization Scopes beyond `departmentId` (`PARTIALLY_SUPPORTED` / `NOT_SUPPORTED`):** `TenantUserRole.departmentId` exists in schema (`V9`) and `RbacService`, **but is not enforced at runtime**; service-layer checks (`InvitationService`, `WorkflowRuntimeService`) use `TenantUser.getPrimaryDepartmentId()` instead. Scopes such as `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `RESOURCE`, and `ASSIGNED_ONLY` are `NOT_SUPPORTED`.
4. **AI Discovery, Physical Document Storage & Malware Scanning (`NOT_SUPPORTED` / `PARTIALLY_SUPPORTED`):** `AttachmentService` (`V6`) is metadata-only (`opaqueStorageKey`), `ScanStatus` lacks `QUARANTINED`/`SCANNING`/`REJECTED`, and no `@Async`/`@Scheduled` worker or `BlueprintAnalyzer` exists.
5. **Frontend Hardcoding (`HARDCODED` in `OrgAdminDashboard.tsx`):** The employee invitation role dropdown in `OrgAdminDashboard.tsx` hardcodes only 3 system roles (`ROLE_TENANT_EMPLOYEE`, `ROLE_TENANT_DEPT_MANAGER`, `ROLE_TENANT_ORG_ADMIN`) instead of dynamically loading `GET /api/rbac/roles`.

---

## 2. Existing Architecture Overview

- **Backend Modules (`apps/api/src/main/java/com/flownexus/modules/`):**
  - `platform` (orgs, activation tokens, support access, super-admin bootstrap)
  - `identity` (auth, JWT, refresh/revoked/reset/verification tokens, RBAC roles/permissions)
  - `organization` (departments, teams, invitations, membership history, org settings, employee lifecycle)
  - `workflowdefinition` (definitions, versions, phases, form fields, conditions)
  - `workflowruntime` (instances, tasks, parallel branches, queues, condition evaluator)
  - `sla`, `notifications`, `attachments`, `dashboards`, `billing`, `audit`, plus `sharedkernel` (`mail`, `security`, `exception`, `web`).
- **Frontend (`apps/web/src/pages/`):** `LoginPage.tsx`, `PlatformLoginPage.tsx`, `ActivateOrganizationPage.tsx`, `VerifyEmailPage.tsx`, `SuperAdminDashboard.tsx`, `OrgAdminDashboard.tsx`, `DeptManagerDashboard.tsx`, `EmployeeDashboard.tsx`.

---

## 3. Answers to the 17 Special Architectural Questions

1. **Can two completely different tenants define completely different departments without source-code changes?**  
   **Yes (`SUPPORTED`).** `Department` (`V2`) and `OrganizationController.createDepartment` (`POST /api/departments`) allow any tenant Org Admin to create arbitrary tenant-scoped department names with zero hardcoded department enums.
2. **Can an organization operate without departments and teams?**  
   **No (`CONFLICT`).** While `TenantUser.primary_department_id`, `TenantUser.primary_team_id` (`V1`), and `workflow_tasks.target_department_id` (`V4`) are nullable, `invitations.department_id`, `invitations.team_id`, `membership_history.department_id`, and `membership_history.team_id` (`V2`) are `NOT NULL`, and `EmployeeController.InviteRequest` (`@NotNull UUID teamId`) + `InvitationService.invite()` require both.
3. **Can departments have multiple upstream and downstream relationships?**  
   **No (`NOT_SUPPORTED`).** `Department` (`V2`) has no parent/child or dependency relationship entity.
4. **Are department dependencies currently separate from workflow routing?**  
   **Partially (`NOT_SUPPORTED` for org dependencies; `SUPPORTED` for workflow routing).** Workflow routing (`WorkflowPhase`, `WorkflowCondition`) exists, while organizational department dependencies do not exist yet—keeping them separate in a new `department_relationships` table is clean.
5. **Can each tenant define its own designations?**  
   **No (`NOT_SUPPORTED`).** No `Designation` or `EmployeeCategory` entity/table/API exists.
6. **Can tenants create custom roles by combining controlled permissions?**  
   **Yes (`SUPPORTED` on backend; `NOT_SUPPORTED` in frontend UI).** `RbacService.createCustomRole()` and `RbacController` (`POST /api/rbac/roles`, `GET /api/rbac/permissions`) allow Org Admins to create tenant custom roles from platform-controlled `TENANT` permissions.
7. **Are designation and authorization role independent?**  
   **Yes (`SUPPORTED` by absence of coupling).** `Role`/`TenantUserRole` have no coupling to HR job titles; any future `Designation` entity must remain strictly separate from `Role`.
8. **Does the authorization system support scopes beyond `departmentId`?**  
   **No (`NOT_SUPPORTED`).** `TenantUserRole` (`V9`) only has `departmentId` (`UUID`). `TEAM`, `BUSINESS_UNIT`, `BRANCH`, `LOCATION`, `RESOURCE`, and `ASSIGNED_ONLY` scopes do not exist.
9. **Are scope restrictions enforced in actual runtime service and repository operations?**  
   **Partially (`PARTIALLY_SUPPORTED`).** Tenant isolation (`tenantId` from `TenantContext`) is strictly enforced everywhere. Department restriction is enforced in `InvitationService.invite()` (lines 86–91) and `WorkflowRuntimeService` (lines 161, 175, 230–233, 830–858) using **`TenantUser.getPrimaryDepartmentId()`**, **not** `TenantUserRole.getDepartmentId()`. `JwtAuthenticationFilter` (lines 50–60) does not load `TenantUserRole.departmentId` into `AuthenticatedPrincipal`.
10. **Can an invitation be created without department/team assignments where organization structure allows it?**  
    **No (`CONFLICT`).** Blocked by `V2` `NOT NULL` constraints and `EmployeeController.InviteRequest` / `InvitationService.invite()`.
11. **What breaks if `department_id` and `team_id` become nullable?**  
    - `InvitationService.acceptInvitation()` (lines 163–167) unconditionally inserts `MembershipHistory` with `departmentId` and `teamId` (currently `NOT NULL` in `V2`).
    - `EmployeeLifecycleService.reactivate()` / `OrgAdminDashboard.tsx` assume department/team selection for invitations.
    - `WorkflowRuntimeService` (`targetDepartmentId == null`) already falls back safely for org-wide/assignee tasks (line 852), but `DeptManager` queue filtering (`findAllByTenantIdAndStatusAndTargetDepartmentId`) requires a `mgrDept` (`primaryDepartmentId`).
12. **Is workflow task assignment dependent on a department always existing?**  
    **No (`SUPPORTED` for null `targetDepartmentId`).** `workflow_tasks.target_department_id` (`V4`, line 40) is nullable, and `WorkflowRuntimeService` (lines 230, 830, 852) explicitly handles `targetDepartmentId == null`.
13. **Can the existing attachment architecture safely support real policy document storage and malware scanning?**  
    **No (`PARTIALLY_SUPPORTED`).** `Attachment` (`V6`, line 72) has `instance_id UUID NOT NULL REFERENCES workflow_instances(id)`, `AttachmentService` stores only an `opaqueStorageKey` string (no binary upload/object storage), and `ScanStatus` has only `PENDING`, `CLEAN`, `INFECTED` (no `QUARANTINED`, `SCANNING`, `REJECTED`, or scanner adapter).
14. **Does an asynchronous infrastructure exist for AI blueprint analysis?**  
    **No (`NOT_SUPPORTED`).** Zero `@Async` or `@Scheduled` annotations exist in `apps/api/src/main/java`; `OutboxEvent` (`V6`) has no background worker.
15. **Can configuration versions be proposed, reviewed, approved, published, and audited?**  
    **No (`NOT_SUPPORTED`).** Only `WorkflowVersion` (`V3`) supports draft/published versioning; no `ConfigurationVersion` or Discovery Blueprint versioning exists.
16. **How can legacy `ACTIVE` organizations be preserved without falsely claiming that they completed the new setup wizard?**  
    Via a backfill migration marking pre-existing `ACTIVE` organizations with existing departments/users as `LEGACY_GRANDFATHERED` (distinct from `ADMIN_APPROVED` and `AI_PROPOSED`), exempting them from the Wizard invitation gate until they opt into creating a new Wizard version (`OD-5` — `PROPOSED FOR PRODUCT OWNER APPROVAL`).
17. **What is the safest implementation sequence that minimizes regression risk?**  
    See `12-implementation-roadmap.md`: (1) Core Discovery Schema & Legacy Grandfathering, (2) Optional Org Structure & Nullable Invitation FKs, (3) Document Storage + Quarantine/Scan Adapter, (4) Async `BlueprintAnalyzer` + Review/Approval Lifecycle, (5) Extensible Scope Enforcement, (6) Frontend Wizard & Dynamic Role/Designation UIs.

---

## 4. Final Read-Only Audit Verdict

**PARTIALLY_SUPPORTED** — Existing tenant isolation, Hybrid RBAC core, organization provisioning/activation, and workflow runtime provide a strong foundation, but dynamic org structures (`BusinessUnit`, `Branch`, `Designation`), flat-org invitation compatibility (`V2` `NOT NULL`), attribute-based scope enforcement (`TenantUserRole.departmentId` & beyond), real document storage/malware scanning, async job execution, and configuration versioning must be built before AI-assisted Organization Discovery can go live safely.
