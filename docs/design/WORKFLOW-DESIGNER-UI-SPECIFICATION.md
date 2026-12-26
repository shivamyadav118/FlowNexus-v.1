# FlowNexus — Workflow Designer & Publisher UI Specification

- **Document:** `docs/design/WORKFLOW-DESIGNER-UI-SPECIFICATION.md`
- **Status:** `PROPOSED FOR PRODUCT OWNER APPROVAL`
- **Target Surface:** `OrgAdminDashboard.tsx` (`Workflows` tab + `DepartmentPortalPanel.tsx` launch link)
- **Design System:** Existing FlowNexus CSS (`styles.css`: `.card`, `.form-grid`, `.table`, `.status-chip`, `.btn-primary`, `.btn-secondary`, `.btn-danger`) — zero new UI frameworks introduced.

---

## 1. Component Architecture (`apps/web/src/components/workflow-designer/`)

1. **`WorkflowListView.tsx`**:
   - Filterable by status (`ALL`, `DRAFT`, `PUBLISHED`, `ARCHIVED`), category, and owning department.
   - Actions: `Open Designer`, `New Version` (if `PUBLISHED`), `Archive`.
2. **`CreateWorkflowModal.tsx`**:
   - Fields: `Name *`, `Category` (optional, e.g. `Procurement`, `IT Operations`, `Finance`, `General`), `Owning Department` (optional), `Description`.
   - Creates `v1` in `DRAFT` and opens `WorkflowDesignerWorkspace`.
3. **`WorkflowDesignerWorkspace.tsx`** (Full-width workspace with top action bar + 6 structured sections):
   - **Header Bar:** Workflow Name, Status Badge (`DRAFT` / `PUBLISHED` / `ARCHIVED`), Version Selector (`v1`, `v2`), `Validate`, `Preview`, `Publish`, `Create New Version`, `← Back to Workflows`.
   - **Read-Only Guard:** When viewing a `PUBLISHED` or `ARCHIVED` version, all inputs are disabled with a clear banner: *"Published versions are immutable. Click 'Create New Version' to edit."*
   - **Sub-tabs inside Designer:**
     1. **Basic Information**: Edit `name`, `category`, `owningDepartment`, `description` (`Save Draft`).
     2. **Stage Builder & Routing**:
        - Ordered stage list (`START`, `FORM`, `HUMAN_TASK`, `APPROVAL`, `CONDITION`, `PARALLEL_SPLIT`, `JOIN`, `END`) with Move Up / Move Down reorder controls, Edit, and Delete.
        - Per-stage configuration drawer: `Stage Name`, `Description`, `Node Type`, `Mandatory / Optional`, **Target Department** (live active tenant departments dropdown — never hardcoded), **Target Role** (live tenant roles from `GET /api/rbac/roles`), and **Parallel Approval Rule** (`ALL` vs `ANY_ONE` on `PARALLEL_SPLIT`/`JOIN`).
     3. **Conditional Routing Editor**:
        - Visual rule builder for `CONDITION` stages: select `Form Field`, `Operator` (`>=`, `<=`, `==`, `!=`, `>`, `<`), `Comparison Value` → auto-generates safe `ConditionEvaluator` syntax (e.g. `estimated_budget >= 50000`), plus `True Branch Target Stage` and `False Branch Target Stage`.
     4. **Dynamic Form Builder**:
        - Attach fields to `FORM` stage: `Label`, `Field Key` (auto-slugified), `Field Type` (`text`, `number`, `amount`, `date`, `dropdown`, `multi_select`, `textarea`, `file_upload`), `Required` toggle, `Help Text`, `Options` (for dropdown/multi-select), `Validation` (min/max/regex), and **Conditional Field Visibility** (show only when `<otherField> <op> <value>`).
     5. **Workflow Preview & Validation Summary**:
        - Left: Visual step-by-step flow diagram (linear + conditional branches + parallel split/join badges) AND interactive Form Preview.
        - Right: Live Validation Summary (`POST .../validate`) listing blocking errors (e.g. unreachable stage, missing `END`, archived department) with one-click jump to the offending stage.
     6. **Publish Confirmation & Version History**:
        - Modal confirmation summarizing version number, stages count, departments involved, and immutability warning before `POST /api/workflows/{id}/publish`.
        - Version History table showing `versionNumber`, `status`, `publishedAt`, `publishedBy`, and `View` / `Clone to New Draft`.

---

## 2. Employee & Manager Runtime Integration
- `EmployeeDashboard` (`Start Workflow`): dynamically renders all `FieldType`s (`textarea`, `multi_select`, `file_upload` via `AttachmentController`, and conditional field visibility!).
- `DeptManagerDashboard` & `OrgAdminDashboard`: `Workflows` tab can launch `WorkflowDesignerWorkspace` (for Org Admin or scoped managers).
