# FlowNexus — Deployment & Operations Runbook (Phase 9)

## 1. Environment Configuration
Required environment variables for production `apps/api`:
- `SPRING_DATASOURCE_URL` — PostgreSQL 16 JDBC URL (`jdbc:postgresql://<host>:5432/flownexus`)
- `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD`
- `FLOW_NEXUS_JWT_SECRET` — Minimum 32-byte cryptographically random secret (never commit to git)
- `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED` — Set `true` only during initial environment bootstrap, then disable (`false`) after creating the initial Platform Super Admin.

## 2. Database Migrations (Flyway)
- Migrations `V1` through `V8` live in `apps/api/src/main/resources/db/migration/`.
- Spring Boot runs Flyway automatically on startup with `spring.jpa.hibernate.ddl-auto=validate`.
- **Pre-release check:** Always take a PostgreSQL logical/physical snapshot before deploying a new migration version.

## 3. Backup, Restore & RPO/RTO Targets
- **Backup:** Daily automated `pg_dump` / WAL archiving to encrypted object storage.
- **Restore verification:** Monthly restore drill into staging DB followed by `/actuator/health` and smoke checks.

## 4. Security & Incident Runbooks
### 4.1 Organization Suspension
1. Platform Super Admin calls `POST /api/platform/organizations/{tenantId}/suspend` with reason.
2. `JwtAuthenticationFilter` immediately rejects all existing tenant JWTs with `401 Unauthorized`.
3. `WorkflowRuntimeService.pauseActiveInstancesForTenant` pauses `IN_PROGRESS` / `SENT_BACK` runs while keeping SLA clocks running.
4. On reactivation (`POST /api/platform/organizations/{tenantId}/activate`), Org Admin reviews `/api/instances/paused` and resolves each run via `RESUME` or `RESTART_EXPIRED`.

### 4.2 Emergency Support Access
1. Requires non-blank `incidentReference` and `reason` (`POST /api/platform/support-access/emergency`, max 4h TTL).
2. Both `PLATFORM` and `TENANT` audit logs record activation.
3. Security/compliance lead must complete `POST /api/platform/support-access/{sessionId}/review-audit` after incident closure.

## 5. Health & Readiness Checks
- Liveness / Readiness: `GET /actuator/health`
- Full automated verification suite: `mvn.cmd -o -f apps/api/pom.xml test`
