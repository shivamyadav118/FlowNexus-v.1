# 03 — Backend API Integration Matrix

**Date:** `2026-12-31`

| Feature / Screen | Classification | Backend Endpoint(s) |
|---|---|---|
| Organization Activation & Sequential `TNTxx` Login | **Fully working with real backend** | `/api/auth/activate-organization`, `/api/auth/identify-organization`, `/api/auth/login` |
| Organization Overview KPIs & Departments | **Fully working with real backend** | `/api/dashboard/org-admin`, `/api/departments`, `/api/organization/core-config` |
| Overview 7-Day Department Performance Chart | **Mock-based** | Fallback series in `uiReferenceMockService.ts` |
| Organization BU / Branch / Location / Hierarchy | **Partially integrated** | `/api/business-units`, `/api/branches`, `/api/locations` live; `reporting_lines` deferred (`OS-DEC-09`) |
| Workflow Builder (`START`/`APPROVAL`/Validation/Publish) | **Fully working with real backend** | `/api/workflows`, `/api/workflows/{id}/versions/{vId}/phases`, `.../validate`, `.../publish` |
| Manufacturing Operations & Reconciliation | **Fully working with real backend** | `/api/v1/manufacturing/**` |
| Inventory & Stock Credit | **Partially integrated** | `/api/v1/manufacturing/products`, `/inventory`, `/inventory/seed` live; per-SKU `reorderLevel` uses `500` default |
| AI Assistant & Proposal Review | **Partially integrated** | `/api/v1/documents/text`, `/api/v1/ai/proposals/**` live; multi-turn chat transcript is UI-scoped |
| Roles & Permissions Management | **Fully working with real backend** | `/api/rbac/roles`, `/api/rbac/permissions`, `/api/employees` |
| Reporting & Async CSV/XLSX/PDF Export | **Fully working with real backend** | `/api/v1/reports/**` |
