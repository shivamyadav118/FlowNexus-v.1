# 04 — Authorization Design & Hybrid RBAC Integration

**Status:** Design Specification (Not Implemented)  
**Baseline:** `RoleConstants`, `RbacService`, `RbacController`, `InvitationService`, `TenantUserRole`, `V9`–`V11`

---

## 1. Strict Domain Concept Separation

FlowNexus enforces a strict boundary between organizational metadata, authorization, and workflow execution:

| Concept | Definition | Stored / Modeled In |
|---|---|---|
| **Business Unit** | High-level division (optional) | Proposed `business_units` |
| **Branch / Location** | Physical site/facility (optional) | Proposed `branches` |
| **Department** | Functional unit (optional) | Existing `departments` (`V2`) |
| **Team** | Sub-group within a department or org (optional) | Existing `teams` (`V2`) |
| **Employee Category** | Employment classification (e.g., Full-Time, Contractor) | Proposed `employee_categories` |
| **Designation / Job Title** | HR title (e.g., "Senior Nurse", "QC Inspector") — **NOT an authorization role** | Proposed `designations` |
| **Role** | Named collection of permissions (system or tenant-custom `ROLE_...`) | Existing `roles` (`V9`–`V11`) |
| **Permission** | Platform-controlled atomic capability key | Existing `permissions` (`V9`) |
| **Authorization Scope** | Attribute restriction defining *where* a role's permissions apply (`ORG`, `BRANCH`, `BUSINESS_UNIT`, `DEPARTMENT`, `TEAM`, `SELF`) | Existing `tenant_user_roles.department_id` (`V9`), extendable with `team_id`, `branch_id`, `business_unit_id` |
| **Workflow Assignee** | Runtime user or role-queue target acting on a `WorkflowTask` | Existing `workflow_tasks` (`V4`–`V5`) |

---

## 2. Integration with Existing Hybrid RBAC (`V9`–`V11`)

1. **Platform vs. Tenant Scope Separation:**
   - `RoleConstants.SCOPE_PLATFORM` (`ROLE_PLATFORM_SUPER_ADMIN`) and `RoleConstants.SCOPE_TENANT` (`ROLE_TENANT_*`) remain strictly separated (`SecurityConfig`, `JwtAuthenticationFilter`).
   - `V10__rbac_constraint_hardening.sql` (`chk_platform_role_no_tenant`, `chk_role_org_tenant_match`) and `V11__rbac_pg_nulls_not_distinct.sql` remain enforced at the database layer.
2. **Platform-Controlled Permission Keys:**
   - The `permissions` table (`PLATFORM_ORG_MANAGE`, `PLATFORM_AUDIT_READ`, `ORG_SETTINGS_READ`, `ORG_EMPLOYEE_MANAGE`, `DEPT_EMPLOYEE_MANAGE`, `TASK_REASSIGN`, `WORKFLOW_EXECUTE`, `RBAC_ROLE_MANAGE`) is **platform-owned**.
   - Neither AI nor Organization Admins can invent new permission keys; custom roles can only select from `permissionRepository.findByScope("TENANT")`.
3. **Custom Tenant Roles (`RbacService.createCustomRole`):**
   - Custom roles proposed in the Architecture Blueprint are validated against `RESERVED_SYSTEM_CODES` and `ROLE_PLATFORM_*` prefix rules, and materialized into `roles` + `role_permissions` only upon Core Configuration `APPROVED`.

---

## 3. Protected Administrative Roles & Privilege-Escalation Controls

Existing protections in `RbacService` and `InvitationService` must be preserved and reflected in Blueprint validation:

- **Protected Roles:** `ROLE_TENANT_ORG_ADMIN`, `ROLE_TENANT_DEPT_MANAGER`, and any custom role containing `PRIVILEGED_PERMISSIONS` (`RBAC_ROLE_MANAGE`, `ORG_EMPLOYEE_MANAGE`).
- **Department Manager Restrictions:**
  - `ROLE_TENANT_DEPT_MANAGER` (or any non-`ORG_ADMIN` role) **cannot**:
    1. Create custom roles with `RBAC_ROLE_MANAGE` or `ORG_EMPLOYEE_MANAGE` (`RbacService.createCustomRole`).
    2. Assign `ROLE_TENANT_ORG_ADMIN` or any privileged role (`RbacService.assignRoleToUser`, `InvitationService.invite`).
    3. Invite, deactivate, or view employees outside their `primaryDepartmentId` (or authorized scope).
    4. Access or modify the Architecture Discovery Wizard or approve Core/Operational configurations.
- **Blueprint Validation Guard:** If AI or a draft blueprint proposes granting `RBAC_ROLE_MANAGE` or `ORG_EMPLOYEE_MANAGE` to a custom role, the UI flags it with a **High-Privilege Warning** requiring explicit `ROLE_TENANT_ORG_ADMIN` confirmation.

---

## 4. Attribute-Based Authorization Scopes & Membership Separation (`OD-4`, `OD-6` — `PROPOSED FOR PRODUCT OWNER APPROVAL`)

- **Membership vs. Role Assignment Separation (`OD-4`):**
  - Organizational membership (`TenantUser.primaryDepartmentId`, `primaryTeamId`, `MembershipHistory`) remains strictly separate from authorization role assignments (`TenantUserRole`).
  - Initial implementation preserves single primary department/team membership; multi-department/multi-team membership is deferred to a future phase and requires explicit Admin acknowledgment when declared as a mandatory requirement.
- **Attribute-Based Scopes:**
  1. Store `scope_type` (`ORG`, `BUSINESS_UNIT`, `BRANCH`, `DEPARTMENT`, `TEAM`, `SELF`) on role definitions or blueprint mappings.
  2. Extend `TenantUserRole` (via a future additive migration) with optional `team_id`, `branch_id`, and `business_unit_id` scope attributes, enforced in service-layer authorization checks alongside `TenantContext.requireTenantId()`.
  3. Never trust client-supplied `tenantId`, `departmentId`, or scope claims; derive `tenantId` exclusively from JWT `AuthenticatedPrincipal` and scope attributes from database-backed `TenantUser` / `TenantUserRole`.
- **Permission Change Safeguards (`OD-6`):**
  - Configuration version updates must display **added** and **removed** permissions separately and require explicit confirmation before expanding existing users' privileges.
  - Approved permission revocations must take effect immediately by calling `TenantUser.bumpTokenVersion()` and revoking active `RefreshToken` records (`IdentityUserService.revokeAllRefreshTokensForUser`), accompanied by `ROLE_PERMISSIONS_UPDATED` audit events.

---

## 5. Tenant Isolation Considerations

- Every `organization_discovery_*` table (`discovery_sessions`, `discovery_answers`, `discovery_documents`, `architecture_blueprints`, `configuration_versions`) must include `tenant_id UUID NOT NULL REFERENCES organizations(tenant_id)` and be queried exclusively with `tenantId` from `TenantContext.requireTenantId()`.
- Cross-tenant document or blueprint access must return non-disclosing `404 Not Found` (matching Phase 1–4 conventions).
- AI analysis requests must only pass data belonging to a single `tenantId` per invocation—never mixing documents or answers across tenants.
