# FlowNexus — Electronics Manufacturing Requirements Gap Analysis

- **Document:** `docs/qa/ELECTRONICS-MANUFACTURING-REQUIREMENTS-GAP-ANALYSIS.md`
- **Status:** `COMPLETE — WAITING FOR PRODUCT OWNER REVIEW`
- **Date:** 2026-12-26

---

## 1. Existing vs. Missing Capabilities for Apex Electricals

| Capability | Status | Evidence / Gap |
|---|---|---|
| Multi-tenant Org Registration, SMTP Activation & Telemetry | **IMPLEMENTED** | `PlatformController`, `SuperAdminDashboard`, Brevo SMTP, Chrome E2E verified |
| Core Configuration Versioning & Approval Gate | **IMPLEMENTED** | `OrganizationSettings` (`V16`/`V17`), `PhaseB` & Chrome E2E verified |
| Departments, Teams, Department Portal & Employee Portal | **IMPLEMENTED** | `OrganizationController`, `DepartmentPortalPanel`, `EmployeePortalModal` |
| Reusable Job-Title Designations (`ACTIVE → ARCHIVED`) | **IMPLEMENTED** | `DesignationService`, `V17`/`V18`, PostgreSQL `ex_edh_no_overlap` |
| Employee Invite, SMTP Email, Accept & Deactivate/Reactivate | **IMPLEMENTED** | `InvitationService`, `SmtpInvitationEmailSender`, `AcceptInvitationPage`, `EmployeeLifecycleService` |
| Tenant Custom Roles & Scoped RBAC | **PARTIAL** | Role creation & assignment work; missing role revocation, permission editing, and BU/Branch/Location backing tables |
| Multi-Plant Organization Structure (`BU`, `Branch`, `Location`, `Dept-Location M:N`, `Transfer`) | **MISSING** | Designed in `LLD-03-Organization-Structure/` (`V19+`), awaiting implementation |
| Visual Workflow Designer, Stage/Condition/Form Builder & Publisher UI | **MISSING (Frontend)** | Backend `V3` exists; Phase 2 LLD (`LLD-03-WORKFLOW-DESIGNER-PUBLISHER.md`) ready for PO review |
| Automated SLA Escalation & `@Scheduled` Evaluator | **MISSING** | `SlaService` is manual-only and has no escalation target/reassignment logic |
| Workflow Attachments UI & Task Reassignment UI | **MISSING (Frontend)** | Backend `AttachmentController` & `QueueController.reassign` exist; UI not wired |

---

## 2. Prioritized Development Roadmap
1. **Phase 2 (Next):** Implement **Workflow Designer & Publisher** (`V19`, `WorkflowGraphValidator`, `WorkflowDefinitionService` CRUD + separated authoring permissions + audit, `ANY_ONE` parallel join, and `WorkflowDesignerWorkspace` UI) → unlocks Workflows A–E end-to-end in Chrome.
2. **Phase 3:** Implement **SLA Escalation Engine & `@Scheduled` Evaluator** + `QueueController.reassign` UI + `AttachmentController` UI.
3. **Phase 4:** Implement **RBAC Revocation/Edit** + **LLD-03 Organization Structure** (Business Units, Branches, Plants/Locations, Department-Location M:N, and Employee Transfers).
4. **Phase 5 (Future):** **AI-Assisted Organization Discovery & AI Workflow Generation** (draft-only proposals requiring human Org Admin validation & publishing).

---

## 3. Decisions Requiring Product Owner Approval
- `WF-DEC-01`–`WF-DEC-03` (from `FLOWNEXUS-PHASE2-DESIGN-READINESS-REPORT.md`)
- `APEX-DEC-01`–`APEX-DEC-03` (from `ELECTRONICS-MANUFACTURING-BUSINESS-REQUIREMENTS.md`)
- `OS-DEC-01`–`OS-DEC-09` (already approved; preserved without modification)
- `PO-DEC-01`–`PO-DEC-05` (already approved; preserved without modification)
