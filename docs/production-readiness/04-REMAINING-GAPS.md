# FlowNexus — Phase 3/9: Remaining Gaps & Deferred Features

**Date:** `2026-12-30`

## 1. Operational / Environmental Prerequisites (Non-Code)
1. **Render Secrets & URLs (`sync: false` in `render.yaml`):** Operator must configure `FLOW_NEXUS_DB_URL`, `BREVO_API_KEY`, `MAIL_FROM`, `APP_FRONTEND_URL`, `APP_ALLOWED_ORIGINS`, `FLOW_NEXUS_PLATFORM_BOOTSTRAP_EMAIL`, and `FLOW_NEXUS_PLATFORM_BOOTSTRAP_PASSWORD` in Render Dashboard before first live deploy.
2. **Post-Bootstrap Hardening:** Disable `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=false` after initial Super Admin login.

## 2. Non-Blocking / Deferred Items
1. **Deferred by Approved Decisions:**
   - `OS-DEC-09` (Live Reporting Hierarchy)
   - `MFG-DEC-01` (Full MRP), `MFG-DEC-02` (IoT/PLC), `MFG-DEC-03` (Cost Accounting/GL), `MFG-DEC-04` (Supplier EDI)
2. **P3 Low-Severity Enhancement:**
   - `Calendar` and `Team Collaboration` tabs in `EmployeeDashboard` are not implemented as backend modules (all implemented tabs use real live APIs with zero mock data).
