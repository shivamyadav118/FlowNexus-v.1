# 16 — Phased Evolution Implementation Roadmap

Because Phases `P-0A` through `P-5` (`V1`–`V27`) are already implemented and verified, the remaining evolution roadmap builds incrementally on the existing baseline:

1. **Phase E-1 — Stabilization & Governance Sign-Off:**
   - Ratify `OS-DEC-09` (Reporting Hierarchy) and `MFG-DEC-01`–`04` scope boundaries with Product Owner.
2. **Phase E-2 — Organization Hierarchy & Capability Registry (`V28`):**
   - Add `departments.parent_department_id` (sub-departments), `employee_reporting_lines` (after `OS-DEC-09`), and `BusinessOperationRegistry`.
3. **Phase E-3 — Personalized Workspace & Dynamic Navigation (`V29`):**
   - Drive React sidebar navigation and operation shortcuts from backend `DashboardEngine` + `BusinessOperationRegistry` + user permissions.
4. **Phase E-4 — Workflow Delegation & Application Templates:**
   - Add task delegation and optional Leave/Purchase/Asset workflow templates.
5. **Phase E-5 — Extended Manufacturing (`V30+`):**
   - Add Suppliers/POs, Work Centers & Machine Allocation, and Cost Sheets (when `MFG-DEC-*` are approved).
6. **Phase E-6 — Live LLM Adapter for AI Configurator:**
   - Wire `AiModelProvider` to live LLM with strict `BusinessOperationRegistry` validation and cost/token metering.
