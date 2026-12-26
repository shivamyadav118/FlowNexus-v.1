# FlowNexus — Role, Designation & Permission Matrix (Apex Electricals)

- **Document:** `docs/product/requirements/FLOWNEXUS-ROLE-DESIGNATION-PERMISSION-MATRIX.md`
- **Status:** `REFERENCE SECURITY MODEL — DOCUMENTATION ONLY`
- **Date:** 2026-12-26
- **Core Invariant:** **Designation = Job Title only. Role + Scope + Permission = Authorization.** A designation never grants permissions (`PO-DEC-01`, `OS-DEC-08`).

---

## 1. Designation vs. Role Separation
| Employee Example | Designation (Job Title) | Assigned Tenant Role | Exact Authorization Scope |
|---|---|---|---|
| Ramesh (Ceiling Fan Line) | `Production Supervisor` | `CF_PROD_SUPERVISOR` (Custom) | `DEPARTMENT: Production` / `TEAM: Ceiling Fan Production` |
| Suresh (LED Line) | `Production Supervisor` | `LED_PROD_SUPERVISOR` (Custom) | `DEPARTMENT: Production` / `TEAM: LED Production` |
| Anita (Quality) | `Quality Inspector` | `QC_INSPECTOR` (Custom) | `DEPARTMENT: Quality Control` |
| Vikram (Finance) | `Finance Approver` | `FINANCE_APPROVER` (Custom) | `DEPARTMENT: Finance` |

---

## 2. Role-Permission-Scope Matrix

| Role | Scope | User & Team Visibility | Workflow Authoring (`Create / Edit / Validate / Publish`) | Workflow Execution & Task Actions | Approval Authority |
|---|---|---|---|---|---|
| **`ROLE_TENANT_ORG_ADMIN`** *(System)* | `ORGANIZATION` | All depts, teams, employees | **Create, Edit, Validate, Publish, Archive** across org | Start, View all, Reassign, Cancel | Org-wide approvals |
| **`CF_PROD_SUPERVISOR`** *(Custom)* | `TEAM: Ceiling Fan Production` (`DEPARTMENT: Production`) | Own team / dept (`Production`) | **Create Draft & Edit Draft** *(if explicitly granted `WORKFLOW_DRAFT_CREATE`/`EDIT`)*; **No Publish** unless granted | Start Dispatch/Shortage/Maintenance; Claim & complete `Production` tasks | Team-level operational sign-off |
| **`PROD_OPERATOR`** *(Custom)* | `TEAM` (assigned line) | Self + own team queue | **None** | Start Maintenance/Shortage requests; Claim & complete own line tasks | **None** |
| **`QC_INSPECTOR`** *(Custom)* | `DEPARTMENT: Quality Control` | `Quality Control` dept only | **None** | Claim & complete `Quality Control` inspection tasks; Reject batch / Send-back | **Approve / Reject** QC inspection stages |
| **`WAREHOUSE_EXEC`** *(Custom)* | `DEPARTMENT: Stores and Warehouse` | `Stores and Warehouse` dept only | **None** | Claim & complete stock verification & goods receipt tasks | Confirm stock / receipt |
| **`PURCHASE_APPROVER`** *(Custom)* | `DEPARTMENT: Purchase` | `Purchase` dept only | **None** | Claim & complete procurement tasks; Upload vendor quotes | **Approve / Reject** procurement stages |
| **`FINANCE_APPROVER`** *(Custom)* | `DEPARTMENT: Finance` | `Finance` dept only | **None** | Claim & complete budget clearance tasks | **Approve / Reject / Send-back** financial stages |
| **`DISPATCH_COORDINATOR`** *(Custom)* | `DEPARTMENT: Dispatch and Logistics` | `Dispatch and Logistics` dept only | **None** | Claim & complete dispatch & shipment tasks | Final dispatch confirmation |

---

## 3. Existing vs. Proposed RBAC Support
- **Implemented:** `RbacController` (`GET /api/rbac/permissions`, `GET /api/rbac/roles`, `POST /api/rbac/roles`, `POST /api/rbac/users/{userId}/roles`), `AuthorizationScopeEvaluator` (exact-ID matching for `ORGANIZATION`, `DEPARTMENT`, `TEAM`), `V14`/`V15` constraints.
- **Proposed Additions:**
  1. Fine-grained workflow authoring permissions (`WORKFLOW_DRAFT_CREATE`, `WORKFLOW_DRAFT_EDIT`, `WORKFLOW_VALIDATE`, `WORKFLOW_PUBLISH`) enforced in `WorkflowDefinitionService`.
  2. Role revocation (`DELETE /api/rbac/users/{userId}/roles/{roleId}`) & user-role listing (`GET /api/rbac/users/{userId}/roles`).
  3. Backing tables (`V19+` LLD-03) for `BUSINESS_UNIT`, `BRANCH`, and `LOCATION` scopes.
