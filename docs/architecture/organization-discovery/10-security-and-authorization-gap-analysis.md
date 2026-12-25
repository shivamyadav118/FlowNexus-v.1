# 10 — Security and Authorization Gap Analysis (Phase A Audit)

**Status:** Read-Only Security Audit  
**Inspected:** `JwtTokenService.java`, `JwtAuthenticationFilter.java`, `SecurityConfig.java`, `AuthService.java`, `RbacService.java`, `RbacController.java`, `InvitationService.java`, `WorkflowRuntimeService.java`, `TenantContext.java`

---

## 1. End-to-End Scope Enforcement Trace

1. **JWT Generation (`JwtTokenService.java:55-86`):**
   - Claims include `sub` (`actorId`), `scope` (`PLATFORM` | `TENANT`), `tenantId`, `orgId`, `email`, `roles` (list of `roleCode`), `tv` (`tokenVersion`), and `jti`.
   - **Finding:** `TenantUserRole.departmentId` (and any scope attributes) are **not** included in JWT claims.
2. **Request Filter (`JwtAuthenticationFilter.java:47-66`):**
   - Validates JWT signature & expiry, calls `authService.isPrincipalActive(principal)` (checks `revoked_tokens`, `Organization.isActive()`, `TenantUser.isActive()`, and `tokenVersion`).
   - Populates `GrantedAuthority` with `SCOPE_PLATFORM`/`SCOPE_TENANT`, each `roleCode`, and each resolved `permissionCode` (`authService.resolvePermissions(principal)`).
   - **Finding:** `resolvePermissions` (`AuthService.java:416-431`) unions permissions across all `roles` globally for the user—it does **not** bind permissions to `TenantUserRole.departmentId`.
3. **Service-Layer Enforcement:**
   - **Tenant isolation (`SUPPORTED`):** `TenantContext.requireTenantId()` derives `tenantId` solely from `SecurityContextHolder`; cross-tenant queries return non-disclosing `404`.
   - **Department restriction (`PARTIALLY_SUPPORTED`):**
     - `InvitationService.invite()` (`lines 86-91`) checks `TenantUser.getPrimaryDepartmentId()` for `ROLE_TENANT_DEPT_MANAGER`.
     - `WorkflowRuntimeService` (`lines 161, 175, 230-233, 830-858`) checks `TenantUser.getPrimaryDepartmentId()`.
     - **Gap:** If a user is assigned a custom role scoped to a specific `departmentId` via `RbacController.assignRole` (`TenantUserRole.departmentId`), runtime services **ignore `TenantUserRole.departmentId`** and check only `TenantUser.primaryDepartmentId`!

---

## 2. Security Findings Summary

| ID | Severity | Status | Evidence & Finding | Recommended Safeguard |
|---|---|---|---|---|
| **SEC-1** | **High** | `PARTIALLY_SUPPORTED` | `TenantUserRole.departmentId` (`TenantUserRole.java:30`) is persisted by `RbacService.assignRoleToUser()` but never enforced by `JwtAuthenticationFilter`, `InvitationService`, or `WorkflowRuntimeService`. | Enforce scope attributes from `TenantUserRole` (and future `scope_type`, `team_id`, `branch_id`, `business_unit_id`) in a central `AuthorizationScopeEvaluator`. |
| **SEC-2** | **High** | `HARDCODED` (UI) | `OrgAdminDashboard.tsx:449-453` hardcodes 3 system roles in the invitation dropdown. Backend `InvitationService.invite()` (`lines 94-100`) properly validates roles and blocks `DEPT_MANAGER` from granting privileged roles, so security is intact on the backend, but custom roles are unusable in UI. | Load `GET /api/rbac/roles` dynamically in `OrgAdminDashboard.tsx` while keeping backend `RbacService`/`InvitationService` guards authoritative. |
| **SEC-3** | **High** | `NOT_SUPPORTED` | No permission-change diff/revocation invalidation workflow exists when modifying custom role permissions (`OD-6`). Currently `RbacService` only has `createCustomRole` (no `updateRolePermissions`). | When role-permission editing is added, require explicit added/removed diff confirmation and call `TenantUser.bumpTokenVersion()` + `revokeAllRefreshTokensForUser()`. |
| **SEC-4** | **Medium** | `SUPPORTED` (Preserved) | Platform vs. Tenant separation (`RoleConstants`, `SecurityConfig`), `RESERVED_SYSTEM_CODES` protection (`RbacService.java:32-37`), and `PRIVILEGED_PERMISSIONS` guard (`RbacService.java:38, 116-118, 160-162`) are solid. | Preserve all existing guards; block AI from proposing `ROLE_PLATFORM_*` or non-`TENANT` permissions. |
| **SEC-5** | **Medium** | `NOT_SUPPORTED` | No prompt-injection sanitization, binary quarantine, or malware scanner exists for policy documents. | Enforce `UPLOADED -> QUARANTINED -> SCANNING -> CLEAN / REJECTED` before text extraction (`OD-3`). |
