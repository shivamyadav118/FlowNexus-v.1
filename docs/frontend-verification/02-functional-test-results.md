# 02 — Functional Test Results

**Date:** `2026-12-31`  
**QA Account:** `ORG-96N2GQDH` / `TNT01` (activated live via `/activate-organization?token=qa-verify-token-7779`)

| Screen | Action Performed | Expected Behavior | Actual Behavior | API Endpoint & Status | Result |
|---|---|---|---|---|---|
| **Activation** | Submit password `QaAdmin@12345!` | Activate org, generate sequential `TNT01` ID | Org activated; `TNT01` displayed | `POST /api/auth/activate-organization` (`200 OK`) | **PASS** |
| **Login** | Identify `ORG-96N2GQDH` + login `TNT01` | Authenticate & route to `/dashboard/org-admin` | Redirected cleanly to Org Admin dashboard | `POST /api/auth/identify-organization` (`200`), `POST /api/auth/login` (`200`) | **PASS** |
| **Overview** | Load KPIs + click `Export report` | Show live KPIs; navigate to Reports | `Total employees: 1`; routed to Reports | `GET /api/dashboard/org-admin` (`200`) | **PASS** |
| **Organization** | Create BU `BU_MFG` / `Manufacturing BU` | Persist BU & update hierarchy tree | Tree & BU catalog updated immediately | `POST /api/business-units` (`201 Created`) | **PASS** |
| **My Workspace** | Load workspace + click `Open workflows` | Show KPIs & route to Workflows | Rendered cleanly; navigated to Workflows | `GET /api/workflows`, `/api/queues/tasks` (`200`) | **PASS** |
| **Workflow Builder** | Create `Fan Order Fulfilment`, add `Check Inventory` node, click `Validate Graph` | Save workflow & phase, report graph validation | Displayed `[NO_END_NODE]` validation issue | `POST /api/workflows` (`201`), `POST .../phases` (`201`), `POST .../validate` (`200`) | **PASS** |
| **Manufacturing** | Create `FAN-100` + click `Run Reconciliation Check` | Persist SKU & ledger; verify balanced | `Reconciliation PASSED across 1 ledgers.` | `POST /api/v1/manufacturing/products` (`201`), `GET .../reconcile` (`200`) | **PASS** |
| **Inventory** | Credit `1,000` units of `FAN-100` via modal | Update ledger & turn badge `In stock` | `FAN-100` updated to `1,000` (`In stock`); `Low stock` KPI `1 -> 0` | `POST /api/v1/manufacturing/inventory/seed` (`200 OK`) | **PASS** |
| **AI Assistant** | Send SOP prompt + click `Approve proposal` | Generate proposal v1 & approve | `PENDING_REVIEW` -> `APPROVED`; `Publish proposal` enabled | `POST /api/v1/documents/text` (`201`), `.../proposals/generate` (`201`), `.../approve` (`200`) | **PASS** |
| **Roles & Settings** | Load Roles & Permissions panel | Display system/custom roles & permissions | Loaded 3 roles & 11 permissions cleanly | `GET /api/rbac/roles`, `/api/rbac/permissions` (`200 OK`) | **PASS** |
