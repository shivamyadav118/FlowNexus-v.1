# 04 — Mock & Missing Functionality Report

**Date:** `2026-12-31`

All isolated mock/placeholder elements live in `apps/web/src/api/uiReferenceMockService.ts`:

1. **7-Day Department Performance Chart Series:** Backend summary endpoint returns aggregate totals; a daily bucketed analytics endpoint is needed to replace `getDepartmentPerformanceSeriesFallback`.
2. **Per-SKU Reorder Level (`DEFAULT_REORDER_LEVEL = 500`):** `mfg_products` / `V25` does not yet store a configurable `reorder_level` column per SKU.
3. **Employee Reporting Lines (`OS-DEC-09`):** Deferred by Product Owner decision (`OS-DEC-09`); UI displays `— (OS-DEC-09 Deferred)`.
4. **AI Conversational Chat History & Live LLM Backend:** `documentintelligence` and `aiconfigurator` persist documents and immutable proposals; conversational chat bubbles are UI-scoped until a live LLM conversation endpoint is added.
5. **Overview "Recent Operations" Audit Table:** Can be wired directly to existing `/api/audit/tenant` in a minor follow-up if desired.
