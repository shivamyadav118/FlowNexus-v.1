# FlowNexus — Phase 7: Production Readiness & Infrastructure Audit

**Date:** `2026-12-30`

| Check | Status | Evidence / Notes |
|---|---|---|
| Production env vars (`render.yaml`, `application-prod.yml`) | **VERIFIED (Manual Secrets Required)** | Duplicate `SPRING_PROFILES_ACTIVE` removed from `render.yaml`. Operator must set `FLOW_NEXUS_DB_URL`, `BREVO_API_KEY`, `MAIL_FROM`, `APP_FRONTEND_URL`, `APP_ALLOWED_ORIGINS` in Render Dashboard. |
| PostgreSQL 16 & Flyway (`V1`–`V26`) | **VERIFIED** | `ddl-auto: validate`, `open-in-view: false`, forward-only migrations `V1`–`V26`. |
| JWT & Refresh Cookies | **VERIFIED** | `FLOW_NEXUS_JWT_SECRET` (`generateValue: true` on Render), `FLOW_NEXUS_ACCESS_TOKEN_TTL_MINUTES=30`, `SameSite=None` for cross-origin Render deployment. |
| CORS & Security Headers | **VERIFIED** | `Idempotency-Key` allowed; `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy` enforced. |
| Email (`prod` = Brevo REST, `dev` = SMTP) | **VERIFIED** | `DualEmailProviderProfileTest`, `RestEmailWorkflowsTest`. |
| Graceful Shutdown & Connection Pool | **VERIFIED** | `server.shutdown: graceful` (`30s`), HikariCP bounded (`max 15`, `min 2`, `10s` timeout). |
| Background Workers & Lease Recovery | **VERIFIED** | `OutboxDispatcher` (`FOR UPDATE SKIP LOCKED` + lease + DLQ) and `ReportExportWorker` (3-phase claim/render/ack + lease recovery + `@Scheduled` schedule runner + live role validation). |
| Health Endpoint (`/actuator/health`) | **VERIFIED** | `HealthController` executes live `SELECT 1` DB probe. |
| Platform Bootstrap Safety | **MANUAL ACTION** | `render.yaml` has `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=true`. Disable or remove bootstrap credentials after initial Super Admin login. |
