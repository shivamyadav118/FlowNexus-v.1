# FlowNexus — Environment Variables Configuration Audit Report

**Date:** 2026-11-30  
**Workspace:** `E:\Nexora v.1`  
**Mode:** Strictly Read-Only Audit (zero configuration, code, `.env`, Docker, or database changes made)

---

## 1. Executive Summary

- **Variables Investigated:** **9** environment variables defined in `.env`.
- **Status Breakdown:**
  - **Used (when loaded into OS/container environment):** **9 / 9** (`1` by Docker Compose, `8` by Spring Boot `application.yml` → Java beans).
  - **Unused:** **0** (however, **all 9** are *not* automatically loaded from root `.env` by `mvn spring-boot:run` or `docker compose -f infra/docker-compose.yml`).
  - **Uncertain:** **0**.
- **Critical Findings:**
  1. **Root `.env` is NOT auto-loaded by `mvn spring-boot:run` or `docker compose -f infra/docker-compose.yml`:** Spring Boot has no `dotenv` dependency (`apps/api/pom.xml`) and no `spring.config.import` (`apps/api/src/main/resources/application.yml`), so `mvn spring-boot:run` falls back to `application.yml` defaults unless OS env vars are exported. Similarly, `docker compose -f infra/docker-compose.yml` looks for `infra/.env` (which does not exist), not root `.env`, unless `--env-file .env` is passed.
  2. **Actual `.env` contains active bootstrap credentials:** Contrary to `.env.example` (which sets `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=false` and empty credentials), the local `.env` (lines 16–18) currently has `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=true` with populated email/password values (masked here).
  3. **Database URL mismatch:** Both `.env:7` and `application.yml:5` still specify `jdbc:postgresql://localhost:5432/flownexus`, which routes to Windows PostgreSQL 18 on `localhost` (`::1:5432`) instead of the proposed `jdbc:postgresql://127.0.0.1:5433/flownexus`.
  4. **Property name mismatch in `AttachmentService`:** `AttachmentService.java:42` reads `${flownexus.jwt.secret:...}` instead of `${flownexus.security.jwt-secret}`, so `FLOW_NEXUS_JWT_SECRET` does **not** override attachment HMAC signing; `AttachmentService` silently uses its hardcoded fallback secret.

---

## 2. Complete Variable Inventory

All 9 variables from `.env` (actual secret values masked):

| Variable | Defined In | Consumed By | Configuration Mapping | Runtime Purpose | Status | Default Value (if missing) | Security Concern |
|---|---|---|---|---|---|---|---|
| `POSTGRES_PASSWORD` | `.env:4` | `infra/docker-compose.yml:8` | Docker Compose `environment.POSTGRES_PASSWORD` | Sets `postgres` container password on initial volume creation | **Used** (Docker Compose only, requires `--env-file .env` or `infra/.env`) | `flownexus` (`${POSTGRES_PASSWORD:-flownexus}`) | Weak default; ignored on already-initialized `infra_pgdata` volume |
| `FLOW_NEXUS_DB_URL` | `.env:7` | `application.yml:5` → Spring Boot `DataSourceAutoConfiguration` | `spring.datasource.url` | JDBC URL for PostgreSQL & Flyway | **Used** (via OS env) | `jdbc:postgresql://localhost:5432/flownexus` | `localhost:5432` resolves to Windows PG 18 (`::1`) instead of Docker PG 16 |
| `FLOW_NEXUS_DB_USER` | `.env:8` | `application.yml:6` → Spring Boot `DataSourceAutoConfiguration` | `spring.datasource.username` | DB username for HikariCP & Flyway | **Used** (via OS env) | `flownexus` | Dev default only |
| `FLOW_NEXUS_DB_PASSWORD` | `.env:9` | `application.yml:7` → Spring Boot `DataSourceAutoConfiguration` | `spring.datasource.password` | DB password for HikariCP & Flyway | **Used** (via OS env) | `flownexus` | Hardcoded weak dev fallback in `application.yml` |
| `FLOW_NEXUS_JWT_SECRET` | `.env:12` | `application.yml:32` → `JwtTokenService` (`JwtTokenService.java:28`) | `flownexus.security.jwt-secret` | HMAC-SHA key for signing/verifying access JWTs | **Used** (via OS env) | `dev-only-change-this-32-byte-minimum-secret-key-0000` | **High:** Hardcoded fallback in `application.yml` allows token forgery if unset in prod |
| `FLOW_NEXUS_ACCESS_TOKEN_TTL_MINUTES` | `.env:13` | `application.yml:33` → `JwtTokenService` (`JwtTokenService.java:29`) | `flownexus.security.access-token-ttl-minutes` | Access JWT lifetime in minutes | **Used** (via OS env) | `30` | Non-numeric value fails context startup; `<=0` issues immediately expired tokens |
| `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED` | `.env:16` | `application.yml:36` → `PlatformBootstrapRunner` (`PlatformBootstrapRunner.java:34`) | `flownexus.platform.bootstrap.enabled` | Enables initial Super Admin creation on startup | **Used** (via OS env) | `false` | `.env:16` currently has `true`; should be `false` after initial bootstrap |
| `FLOW_NEXUS_PLATFORM_BOOTSTRAP_EMAIL` | `.env:17` | `application.yml:37` → `PlatformBootstrapRunner` (`PlatformBootstrapRunner.java:35`) | `flownexus.platform.bootstrap.email` | Initial Super Admin email (normalized lowercase) | **Used** (via OS env) | `""` (empty; skips bootstrap) | Populated in local `.env:17` (masked) |
| `FLOW_NEXUS_PLATFORM_BOOTSTRAP_PASSWORD` | `.env:18` | `application.yml:38` → `PlatformBootstrapRunner` (`PlatformBootstrapRunner.java:36`) | `flownexus.platform.bootstrap.password` | Initial Super Admin raw password (BCrypt-hashed before save) | **Used** (via OS env) | `""` (empty; skips bootstrap) | **High:** Plaintext password stored in `.env:18` (masked) with `ENABLED=true` |

---

## 3. PostgreSQL Configuration Trace

### Verified Facts
- **Docker Compose (`infra/docker-compose.yml:5-9`):**
  - `POSTGRES_DB: flownexus` — **hardcoded** (not parameterized).
  - `POSTGRES_USER: flownexus` — **hardcoded** (not parameterized).
  - `POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:-flownexus}` — **configurable**, defaults to `flownexus`.
- **Spring Boot (`apps/api/src/main/resources/application.yml:4-7`):**
  - `spring.datasource.url: ${FLOW_NEXUS_DB_URL:jdbc:postgresql://localhost:5432/flownexus}`
  - `spring.datasource.username: ${FLOW_NEXUS_DB_USER:flownexus}`
  - `spring.datasource.password: ${FLOW_NEXUS_DB_PASSWORD:flownexus}`
- **Credential Alignment:** Docker and Spring Boot credentials are intentionally identical (`flownexus` / `flownexus`) for local dev convenience.
- **Environment Override:** OS environment variables (`FLOW_NEXUS_DB_*`) override `application.yml` defaults.
- **`.env` Loading by `mvn spring-boot:run`:** `.env` is **NOT** loaded when running `mvn spring-boot:run` (verified: no `dotenv` dependency in `apps/api/pom.xml`, no `spring.config.import` in `application.yml`, no `.vscode/launch.json`).

---

## 4. JWT Configuration Trace

### Verified Facts
- **Property Reading:** `JwtTokenService` (`apps/api/src/main/java/com/flownexus/modules/identity/application/JwtTokenService.java:27-33`) reads:
  - `@Value("${flownexus.security.jwt-secret}") String secret` (from `application.yml:32` → `FLOW_NEXUS_JWT_SECRET`)
  - `@Value("${flownexus.security.access-token-ttl-minutes:30}") long ttlMinutes` (from `application.yml:33` → `FLOW_NEXUS_ACCESS_TOKEN_TTL_MINUTES`)
- **Signing & Verification:**
  - `JwtTokenService.issue(...)` (`lines 55-86`) signs tenant and platform JWTs with `Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))` and sets `expiration(Date.from(now.plus(ttlMinutes, ChronoUnit.MINUTES)))`.
  - `JwtTokenService.parse(String jwt)` (`lines 88-113`) verifies signatures using `Jwts.parser().verifyWith(secretKey)`.
  - `JwtAuthenticationFilter` (`JwtAuthenticationFilter.java:47`) invokes `jwtTokenService.parse(token)` on every bearer request.
- **Refresh Tokens:** Separate from JWT TTL; `AuthService` (`AuthService.java:82`) reads `@Value("${flownexus.security.refresh-token-ttl-days:7}") long refreshTokenTtlDays` (not in `.env` or `application.yml`).
- **Missing/Invalid Secret or TTL:**
  - If `flownexus.security.jwt-secret` is < 32 bytes, `Keys.hmacShaKeyFor(...)` throws `WeakKeyException` at bean construction, failing startup.
  - Because `application.yml:32` supplies a 53-byte fallback default, missing `FLOW_NEXUS_JWT_SECRET` will **not** fail startup — it silently uses the known dev secret.

### Potential Issue Found
- `AttachmentService` (`apps/api/src/main/java/com/flownexus/modules/attachments/application/AttachmentService.java:42`) injects `@Value("${flownexus.jwt.secret:default-dev-secret-change-me-32bytes-minimum}")` instead of `${flownexus.security.jwt-secret}`. Thus `FLOW_NEXUS_JWT_SECRET` never reaches `AttachmentService`.

---

## 5. Super Admin Bootstrap Trace

### Verified Facts
- **Implementation:** `PlatformBootstrapRunner` (`apps/api/src/main/java/com/flownexus/modules/platform/application/PlatformBootstrapRunner.java:23-76`) implements `ApplicationRunner`.
- **Properties Read (`lines 33-40`):**
  - `flownexus.platform.bootstrap.enabled` (default `false`)
  - `flownexus.platform.bootstrap.email` (default `""`)
  - `flownexus.platform.bootstrap.password` (default `""`)
- **Behavior (`lines 50-75`):**
  - Guarded by `if (!enabled || email == null || email.isBlank() || password == null || password.isBlank()) return;`.
  - Checks `accountRepository.findByNormalizedEmail(normalized).isPresent()` — **idempotent** for the same email (will not duplicate on repeated runs, though changing the email with `enabled=true` would create a second Super Admin).
  - Hashes password with `passwordEncoder.encode(password)` (BCrypt via `SecurityConfig.java:22`) before saving `PlatformAccount` + `PlatformRoleAssignment(ROLE_PLATFORM_SUPER_ADMIN)`.
  - Disabling (`enabled=false`) immediately prevents new bootstrap creation on subsequent restarts.
  - Neither `PlatformBootstrapRunner` nor `application.yml` logs the bootstrap email or password.

---

## 6. Environment Variable Loading and Precedence

Actual configuration chain on this machine:

1. **`.env` (`E:\Nexora v.1\.env`)**:
   - **Docker Compose:** `docker compose -f infra/docker-compose.yml` looks for `infra/.env` (absent), **not** root `.env`, unless `--env-file .env` is explicitly passed.
   - **Maven / Spring Boot:** `mvn spring-boot:run` does **not** read `.env` at all.
2. **OS Environment Variables:** Inherited by `mvn spring-boot:run` and `docker compose`. Currently no `FLOW_NEXUS_*` or `SPRING_*` variables are set in the shell/OS environment.
3. **Spring Boot (`application.yml`):** Only `apps/api/src/main/resources/application.yml` exists (no profile-specific YAML files). Resolves `${VAR:default}` placeholders against OS env vars and Java system properties (`-D...` / `--prop=...`).
4. **Java Beans (`@Value`):** Inject resolved Spring properties (or Java `@Value` defaults when omitted from `application.yml`).

*(IDE check: `.vscode/settings.json` only sets `"java.compile.nullAnalysis.mode": "automatic"`; no `.vscode/launch.json` or `.idea/` env loader exists in the repo.)*

---

## 7. Actual Runtime Configuration Findings

- **Why `localhost:5432` was active:** Both `.env:7` and `application.yml:5` still contain `jdbc:postgresql://localhost:5432/flownexus`. The recovery proposal (`jdbc:postgresql://127.0.0.1:5433/flownexus` in `docs/architecture/flyway-recovery-plan.md`) has **not** been applied yet (pending approval).
- **Mismatch between `.env` and `.env.example`:** `.env.example:17-19` disables bootstrap (`false`, blank credentials), whereas `.env:16-18` has `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=true` with populated credentials (masked).

---

## 8. Unused, Redundant, or Missing Variables

- **Unused in `.env`:** None of the 9 variables are dead code (all 9 map to real Docker Compose or Spring properties), **but** `.env` itself is bypassed at runtime unless explicitly sourced/passed via `--env-file`.
- **Redundant:** `POSTGRES_PASSWORD` and `FLOW_NEXUS_DB_PASSWORD` duplicate the same password value in `.env` (expected, since Docker Compose and Spring Boot use separate variable names).
- **Missing from `.env` / `.env.example` (present in `application.yml` or Java `@Value`):**
  - `FLOW_NEXUS_SMTP_HOST`, `FLOW_NEXUS_SMTP_PORT`, `FLOW_NEXUS_SMTP_USERNAME`, `FLOW_NEXUS_SMTP_PASSWORD`, `FLOW_NEXUS_SMTP_AUTH`, `FLOW_NEXUS_SMTP_STARTTLS`, `FLOW_NEXUS_MAIL_FROM`, `FLOW_NEXUS_MAIL_RESET_URL_BASE` (`application.yml:16-30`)
  - `flownexus.mail.org-activation-url-base` (`SmtpOrganizationActivationEmailSender.java:33`)
  - `flownexus.security.refresh-token-ttl-days` (`AuthService.java:82`)
  - `flownexus.security.org-activation-expiry-hours`, `flownexus.security.org-activation-resend-limit-per-minute` (`PlatformOrganizationService.java:84-85`)
  - `flownexus.jwt.secret` (mismatched property in `AttachmentService.java:42`)

---

## 9. Security and Configuration Risks

1. **Hardcoded JWT secret fallback (`application.yml:32` & `AttachmentService.java:42`):** If `FLOW_NEXUS_JWT_SECRET` is omitted in production, the app starts silently using a publicly known dev secret.
2. **Broken JWT secret wiring in `AttachmentService.java:42`:** Uses `flownexus.jwt.secret` instead of `flownexus.security.jwt-secret`, leaving attachment download signatures on a hardcoded dev secret even when `FLOW_NEXUS_JWT_SECRET` is set.
3. **Bootstrap left enabled in `.env:16-18`:** Plaintext Super Admin credentials are present with `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=true`.
4. **Weak DB password defaults (`application.yml:7`, `docker-compose.yml:8`)** and **`.env` not auto-loaded**, creating silent fallback to defaults.

---

## 10. Recommended Configuration Structure (For Future Approval)

1. Keep `.env` at repo root (gitignored by `.gitignore:17`), and document invoking Docker Compose with `docker compose --env-file .env -f infra/docker-compose.yml up -d`.
2. Either add `spring.config.import: optional:file:.env[.properties],optional:file:../../.env[.properties]` in `application.yml` or explicitly load `.env` in startup scripts so `mvn spring-boot:run` does not silently fall back to defaults.
3. Align `AttachmentService.java:42` to `${flownexus.security.jwt-secret}` and remove/fail-fast on dev secret fallbacks in non-`dev`/`test` profiles.
4. Set `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED=false` and clear bootstrap credentials in `.env` once the initial Super Admin exists.

---

## 11. Questions Requiring Product Owner Approval

1. Should `application.yml` / `docker-compose.yml` be updated to `127.0.0.1:5433` per `docs/architecture/flyway-recovery-plan.md`?
2. Should `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED` in `.env` be reset to `false` (and credentials cleared) after verifying the Super Admin account in `flownexus-postgres`?
3. Should `AttachmentService.java:42` be aligned to `${flownexus.security.jwt-secret}`?
4. Should Spring Boot load `.env` automatically via `spring.config.import` for local development?
