# 05 — Defects & Fix Log

**Date:** `2026-12-31`

| ID | Screen / Component | Defect Description | Severity | Status | Fix Applied |
|---|---|---|---|---|---|
| **BUG-01** | `StructureCatalogPanel.tsx` / `styles.css` | `.inline-form` inputs lacked CSS gap, padding, and borders | Medium | **FIXED** | Added `.inline-form` flexbox layout (`gap: 10px`) and input styling in `styles.css` |
| **BUG-02** | `WorkflowDesignerPanel.tsx` / `styles.css` | Long role codes (`ROLE_TENANT_DEPT_MANAGER`) overflowed the 170px node box | Low | **FIXED** | Added `overflow-wrap: anywhere; word-break: break-word;` on `.fn-wf-node small` |
| **BUG-03** | `AiConfiguratorPanel.tsx` | Single-line `<input>` stripped newlines in SOP prompts & `<pre>` clipped horizontally | Medium | **FIXED** | Replaced `<input>` with `<textarea rows={2}>` and added `whiteSpace: 'pre-wrap'` on `<pre>` |
| **BUG-04** | `AuthContext.tsx` | Unauthenticated `/activate-organization` triggered `POST /api/auth/refresh` returning `401` | Low | **FIXED** | Extended `onPublicRoute` to skip unauthenticated refresh on `/activate-organization`, `/accept-invitation`, `/verify-email` |
| **BUG-05** | `styles.css` (Mobile `<= 850px`) | Single-row horizontal mobile nav clipped rightmost button labels at 390px | Low | **FIXED** | Updated mobile `.fn-nav` to `flex-wrap: wrap` with clean padding |
| **BUG-06** | `index.html` DevTools notice | Console warning: `cdn.tailwindcss.com should not be used in production` (used by `SuperAdminDashboard`) | Low | **OPEN (Non-blocking)** | Migrate `SuperAdminDashboard` utility classes to Vite PostCSS/CSS in future polish |
| **BUG-07** | DevTools accessibility info | 58 form inputs lack explicit `id`/`name` attributes | Low | **OPEN (Non-blocking)** | Add `id`/`name` attributes incrementally to form controls |
