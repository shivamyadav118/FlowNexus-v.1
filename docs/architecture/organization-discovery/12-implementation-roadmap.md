# 12 — Recommended Implementation Roadmap & Prioritized Gap List

**Status:** Design Recommendation (Not Approved / Not Implemented)  
**Note:** Open Decisions `OD-1` through `OD-6` in `06-open-decisions.md` remain **`PROPOSED FOR PRODUCT OWNER APPROVAL`**.

---

## 1. Prioritized Architectural Gap List

| Priority | Gap | Severity | Affected Modules |
|---|---|---|---|
| **P0** | Flat-org invitation `NOT NULL` conflict (`invitations.department_id`, `team_id`, `membership_history`) (`OD-1`) | High | `organization`, `V2` -> future migration |
| **P0** | Runtime scope enforcement ignoring `TenantUserRole.departmentId` & lacking `scope_type` (`SEC-1`) | High | `identity`, `workflowruntime`, `organization` |
| **P1** | Missing `BusinessUnit`, `Branch`, `Designation`, `EmployeeCategory`, `DepartmentRelationship` models | High | `organization`, `identity` |
| **P1** | Missing `ConfigurationVersion` lifecycle (`NOT_STARTED`..`APPROVED`), Core gate on `InvitationService`, and `LEGACY_GRANDFATHERED` backfill (`OD-5`) | High | `organizationdiscovery`, `organization` |
| **P1** | Missing binary document storage, `QUARANTINED -> SCANNING -> CLEAN / REJECTED` pipeline, and text extraction | Medium | `organizationdiscovery`, `attachments` |
| **P2** | Missing async `BlueprintAnalyzer` job runner (`PENDING`..`CANCELLED`), schema validator, and `RULE_BASED_FALLBACK` (`OD-3`) | Medium | `organizationdiscovery` |
| **P2** | Frontend `OrgAdminDashboard.tsx` hardcoding 3 invitation roles instead of `GET /api/rbac/roles` & missing custom role / Setup Wizard UI | Medium | `apps/web` |
| **P2** | Missing role-permission diff & `tokenVersion`/refresh-token invalidation on `vN+1` updates (`OD-6`) | Medium | `identity`, `organizationdiscovery` |

---

## 2. Safest Phased Implementation Sequence (Minimizing Regression Risk)

1. **Milestone 1 — Core Discovery Schema, Legacy Grandfathering & Wizard Draft API:**
   - Add `organizationdiscovery` module (respecting `ModuleBoundaryTest`), Flyway migration for `discovery_sessions`, `discovery_answers`, `configuration_versions`, and safe `LEGACY_GRANDFATHERED` backfill for pre-existing `ACTIVE` organizations (`OD-5`).
   - Implement Setup Wizard draft save/resume APIs (Sections 1–10) without gating existing `InvitationService` yet until UI is ready.
2. **Milestone 2 — Optional Org Structures, Designations & Flat-Org Invitation Compatibility:**
   - Add `business_units`, `branches`, `employee_categories`, `designations`, `department_relationships` (with cycle detection), and nullable `invitations.department_id`/`team_id` (`OD-1`) with backend org-config enforcement.
   - Update `OrgAdminDashboard.tsx` to load dynamic roles (`GET /api/rbac/roles`), designations, and optional departments/teams.
3. **Milestone 3 — Document Ingestion, Quarantine/Scan & Async `BlueprintAnalyzer`:**
   - Implement `discovery_documents` (`UPLOADED -> QUARANTINED -> SCANNING -> CLEAN / REJECTED`), object storage adapter, malware scan gate, and isolated text extraction.
   - Implement async `blueprint_analysis_jobs` (`PENDING -> PROCESSING -> COMPLETED | FAILED | CANCELLED`), `BlueprintAnalyzer` interface, strict allowlist/schema validation, and `RULE_BASED_FALLBACK` (`OD-3`).
4. **Milestone 4 — Blueprint Review, Core Approval Gate & Configuration Versioning:**
   - Implement Blueprint review UI, conflict/clarification resolution (`OD-2`), transactional materialization into `departments`/`teams`/`roles`/`role_permissions`, Core `APPROVED` gate in `InvitationService.invite()`, and `vN+1` permission diff + `tokenVersion`/refresh-token invalidation (`OD-6`).
5. **Milestone 5 — Extensible Authorization Scopes (`TEAM`, `BRANCH`, `BUSINESS_UNIT`, `ASSIGNED_ONLY`):**
   - Extend `TenantUserRole` with `scope_type` and scope IDs; introduce central `AuthorizationScopeEvaluator` enforced across `WorkflowRuntimeService`, `QueueController`, and `OrganizationStructureService`.

---

## 3. Unresolved Product Decisions

All six decisions (`OD-1` through `OD-6`) in `06-open-decisions.md` remain **`PROPOSED FOR PRODUCT OWNER APPROVAL`**. Implementation must not begin until the Product Owner explicitly approves these decisions.
