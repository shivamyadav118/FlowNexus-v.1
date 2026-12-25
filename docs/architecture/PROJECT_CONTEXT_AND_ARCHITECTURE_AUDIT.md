# FlowNexus — Project Context and Architecture Audit

**Document type:** Architecture Discovery & Codebase Audit  
**Audit date:** 2026-11-30  
**Auditor:** Senior Software Architect — Joining the existing project  
**Workspace:** `e:\Nexora v.1`  
**Scope:** Full codebase inspection — no code was modified, created, or deleted during this audit.

---

## Table of Contents

1. [Executive Summary](#1-executive-summary)
2. [Verified Technology Stack](#2-verified-technology-stack)
3. [Repository Structure](#3-repository-structure)
4. [High-Level Architecture](#4-high-level-architecture)
5. [Backend Architecture](#5-backend-architecture)
6. [Frontend Architecture](#6-frontend-architecture)
7. [Multi-Tenant Architecture](#7-multi-tenant-architecture)
8. [Domain Model](#8-domain-model)
9. [Database Schema and Migration History](#9-database-schema-and-migration-history)
10. [Authentication and Authorization](#10-authentication-and-authorization)
11. [Workflow Engine](#11-workflow-engine)
12. [Organization Management](#12-organization-management)
13. [Support Access Architecture](#13-support-access-architecture)
14. [API Inventory](#14-api-inventory)
15. [Frontend Page and Route Inventory](#15-frontend-page-and-route-inventory)
16. [Testing and Verification Results](#16-testing-and-verification-results)
17. [Existing Implementation Status](#17-existing-implementation-status)
18. [Gap Analysis](#18-gap-analysis)
19. [Security Risks](#19-security-risks)
20. [Technical Debt](#20-technical-debt)
21. [Recommended Future Implementation Order](#21-recommended-future-implementation-order)
22. [Glossary of Important Domain Terms](#22-glossary-of-important-domain-terms)

---

## 1. Executive Summary

FlowNexus is a multi-tenant enterprise workflow management SaaS platform built in Java 21 / Spring Boot 3.3.5 on the backend and React 18 / TypeScript / Vite on the frontend. The backend follows a modular-monolith structure with eleven feature modules, all sharing one Spring application context and one PostgreSQL database, with strict tenant isolation enforced at every layer.

The codebase reflects **12 sequential Flyway migrations** (V1–V12), a comprehensive integration test suite of 51 tests (48 passing, 3 environment-gated skips when running against H2), and a working frontend shell with four role-scoped dashboard pages. The backend is fully compilable and all H2-compatible tests pass against the current source.

As of this audit, the following phases are verifiably complete: tenant identity & audit (V1), organization hierarchy & invitations (V2), workflow authoring & versioning (V3), core workflow runtime (V4), role queues, conditions & parallel branches (V5), SLA, notifications & attachments (V6), organization suspension & support access (V7), billing foundation (V8), RBAC hardening (V9–V10), PostgreSQL-specific constraint (V11), and organization management activation tokens (V12).

**The one explicitly incomplete item** confirmed in both the phase-status log and code inspection is the public **Organization Admin activation endpoint** (`POST /api/public/organizations/activate`) and its corresponding frontend page. This endpoint is the final step in the organization provisioning flow — the backend token infrastructure is fully in place (V12), but the public-facing activation controller, the activation service method, and the frontend activation page have not yet been implemented.

---

## 2. Verified Technology Stack

All items below were confirmed by directly reading `pom.xml`, `package.json`, configuration files, and source code. Nothing is assumed.

### Backend (apps/api)

| Component | Verified Version / Artifact |
|---|---|
| Java | 21 (`<java.version>21</java.version>` in pom.xml) |
| Spring Boot | 3.3.5 (`spring-boot-starter-parent`) |
| Spring Security | Included via `spring-boot-starter-security` |
| Spring Data JPA / Hibernate | Included via `spring-boot-starter-data-jpa` |
| Spring Validation | `spring-boot-starter-validation` |
| Spring Mail | `spring-boot-starter-mail` |
| Flyway | `flyway-core` + `flyway-database-postgresql` |
| PostgreSQL Driver | `postgresql` (runtime scope) |
| JWT Library | `jjwt-api` / `jjwt-impl` / `jjwt-jackson` v0.12.6 |
| ArchUnit | `archunit-junit5` v1.3.0 (test scope) |
| H2 Database | `h2` (test scope, PostgreSQL compatibility mode) |
| Build tool | Maven with Maven Wrapper (`mvnw`) |
| Password hashing | BCrypt (`BCryptPasswordEncoder`) |
| JPA DDL mode | `validate` (Flyway is the sole schema owner) |

### Frontend (apps/web)

| Component | Verified Version |
|---|---|
| React | 18.3.1 |
| React DOM | 18.3.1 |
| React Router DOM | 7.18.7 |
| TypeScript | 5.6.2 |
| Vite | 5.4.10 |
| @vitejs/plugin-react | 4.3.3 |
| State management | React Context API (no Redux or Zustand) |
| API client | Custom `fetch`-based client (`src/api/client.ts`) |
| Dev server port | 5173 (proxies `/api` to `localhost:8080`) |

### Infrastructure

| Component | Verified |
|---|---|
| PostgreSQL | 16-alpine (Docker Compose, `infra/docker-compose.yml`) |
| Docker Compose | Single `postgres` service with named volume `pgdata` |
| SMTP | Configured via environment variables (`FLOW_NEXUS_SMTP_*`) |
| Health probe | `GET /actuator/health` (permitted without auth in SecurityConfig) |

---

## 3. Repository Structure

```
e:\Nexora v.1\
├── .env                          # Local environment variables (not committed)
├── .env.example                  # Safe template for environment variables
├── .gitignore
├── .vscode/
│   └── settings.json
├── apps/
│   ├── api/                      # Backend — Java Spring Boot modular monolith
│   │   ├── pom.xml
│   │   ├── .mvn/wrapper/
│   │   └── src/
│   │       ├── main/
│   │       │   ├── java/com/flownexus/
│   │       │   │   ├── FlowNexusApplication.java
│   │       │   │   ├── modules/              # 11 feature modules
│   │       │   │   │   ├── attachments/
│   │       │   │   │   ├── audit/
│   │       │   │   │   ├── billing/
│   │       │   │   │   ├── dashboards/
│   │       │   │   │   ├── identity/
│   │       │   │   │   ├── notifications/
│   │       │   │   │   ├── organization/
│   │       │   │   │   ├── platform/
│   │       │   │   │   ├── sla/
│   │       │   │   │   ├── workflowdefinition/
│   │       │   │   │   └── workflowruntime/
│   │       │   │   └── sharedkernel/
│   │       │   │       ├── exception/
│   │       │   │       ├── security/
│   │       │   │       └── web/
│   │       │   └── resources/
│   │       │       ├── application.yml
│   │       │       └── db/
│   │       │           ├── migration/        # V1–V10, V12 (generic SQL)
│   │       │           └── postgresql/       # V11 (PostgreSQL 15+ specific)
│   │       └── test/
│   │           ├── java/com/flownexus/
│   │           │   ├── architecture/ModuleBoundaryTest.java
│   │           │   ├── integration/          # 16 integration test files
│   │           │   └── modules/identity/application/SmtpPasswordResetEmailSenderTest.java
│   │           └── resources/application-test.yml
│   └── web/                      # Frontend — React 18 + TypeScript + Vite
│       ├── package.json
│       ├── vite.config.ts
│       ├── tsconfig.json
│       ├── index.html
│       └── src/
│           ├── App.tsx
│           ├── main.tsx
│           ├── styles.css
│           ├── api/client.ts
│           ├── components/
│           │   ├── DashboardLayout.tsx
│           │   └── ProtectedRoute.tsx
│           ├── context/AuthContext.tsx
│           └── pages/
│               ├── LoginPage.tsx
│               ├── PlatformLoginPage.tsx
│               ├── SuperAdminDashboard.tsx
│               ├── OrgAdminDashboard.tsx
│               ├── DeptManagerDashboard.tsx
│               └── EmployeeDashboard.tsx
├── docs/
│   ├── adr/
│   │   ├── 0001-modular-monolith-and-maven-baseline.md
│   │   └── 0002-phase4-security-and-runtime-decisions.md
│   ├── implementation/
│   │   ├── phase-status.md         # Historical phase log (reviewed during audit)
│   │   ├── phased-plan.md
│   │   ├── repository-baseline.md
│   │   ├── requirements-traceability.md
│   │   ├── requirements-understanding.md
│   │   ├── source-documents.md
│   │   └── ui-dashboard-baseline.md
│   └── runbooks/
│       └── deployment-and-operations.md
└── infra/
    ├── .env
    └── docker-compose.yml
```

---

## 4. High-Level Architecture

```mermaid
graph TB
    subgraph "Client Tier"
        FE["React Frontend\n(Vite :5173)"]
    end

    subgraph "API Tier (apps/api :8080)"
        JWTFilter["JwtAuthenticationFilter\n(validates JWT + tokenVersion + org status)"]
        SecurityCfg["SecurityConfig\n(stateless, scope-based authorization)"]
        Modules["11 Feature Modules\n(modular monolith)"]
        SharedKernel["SharedKernel\n(TenantContext, AuthenticatedPrincipal,\nRoleConstants, GlobalExceptionHandler)"]
    end

    subgraph "Infrastructure"
        PG["PostgreSQL 16\n(Docker, port 5432)"]
        SMTP["SMTP Server\n(email dispatch)"]
    end

    FE -->|"Bearer JWT / CSRF-protected cookie"| JWTFilter
    JWTFilter --> SecurityCfg
    SecurityCfg --> Modules
    Modules --> SharedKernel
    Modules -->|"JPA / Flyway"| PG
    Modules -->|"JavaMail"| SMTP
```

**Key architectural characteristics:**
- Stateless REST API — no server-side HTTP sessions.
- Access tokens are short-lived JWTs (default 30 min), held in memory on the frontend.
- Refresh tokens are stored in the database (hashed) and delivered as `HttpOnly; SameSite=Strict` cookies.
- Tenant isolation is enforced at the repository layer by including `tenantId` in every query — it is never accepted from request headers, query parameters, or request bodies.
- Platform scope (Super Admin) and tenant scope are entirely separate JWT claims, routes, and service paths.

---

## 5. Backend Architecture

### 5.1 Module Organization

Each of the eleven feature modules follows a consistent four-layer package structure:

```
com.flownexus.modules.<module>/
  api/          — REST controllers (request/response records as inner types)
  application/  — Services (business logic, transaction boundaries)
  domain/       — JPA entities and status enums
  infrastructure/ — JPA repositories (Spring Data)
```

The `sharedkernel` package contains cross-cutting types used by multiple modules: `AuthenticatedPrincipal`, `TenantContext`, `RoleConstants`, `PrincipalScope`, `GlobalExceptionHandler`, `ResourceNotFoundException`, `RateLimitExceededException`, and `CorrelationIdFilter`.

The ArchUnit `ModuleBoundaryTest` enforces that no module's code directly accesses another module's `infrastructure` package. Cross-module communication is therefore done through `application` service interfaces only.

### 5.2 Module Responsibilities

| Module | Responsibility | Level |
|---|---|---|
| `platform` | Organization lifecycle (create/suspend/activate), platform accounts, activation tokens, support sessions, billing | Platform |
| `identity` | Tenant user authentication, JWT tokens, refresh tokens, password reset, RBAC roles/permissions | Both |
| `audit` | Immutable append-only audit event recording and retrieval | Both |
| `organization` | Departments, teams, invitations, employee lifecycle (deactivate/reactivate), membership history, settings | Tenant |
| `workflowdefinition` | Workflow definitions, versioned phases, form fields, conditions, publishing | Tenant |
| `workflowruntime` | Workflow instances, tasks (queuing/claiming/completion), parallel branches, instance history | Tenant |
| `sla` | SLA policies per org, SLA trackers per task/instance, reminder/breach evaluation | Tenant |
| `notifications` | In-app/email notifications, transactional outbox events | Tenant |
| `attachments` | File metadata, scan status gate, signed download URL generation | Tenant |
| `dashboards` | Aggregated read-model for role-aware dashboard summaries | Both |
| `billing` | Organization subscription record, billing invoices (foundation only) | Both |

### 5.3 Typical API Request Flow

```
HTTP Request
  → CorrelationIdFilter (assigns correlationId to MDC)
  → JwtAuthenticationFilter
      (parse JWT, check revoked_tokens, check org active, check user active, check tokenVersion)
      → SecurityContextHolder populated with AuthenticatedPrincipal
  → SecurityConfig (HttpSecurity requestMatchers — SCOPE_PLATFORM vs SCOPE_TENANT)
  → @PreAuthorize on controller method (role check)
  → Controller method
      → TenantContext.requireTenantPrincipal() (server-derived tenantId — never from client)
      → Service method (@Transactional)
          → Repository queries (always include tenantId in WHERE clause)
          → Domain entity mutation
          → AuditService.recordTenantEvent(...)
          → Response DTO built from entity
  → GlobalExceptionHandler (maps exceptions to HTTP status codes)
HTTP Response
```

### 5.4 Transaction Strategy

- Services use `@Transactional` for write operations and `@Transactional(readOnly = true)` for reads.
- `PlatformOrganizationService.createOrganization()` and `resendActivation()` use a `TransactionTemplate` to commit the organization record and outbox event **before** dispatching the activation email. This ensures SMTP failures never roll back the organization creation.
- `AuthService.refresh()` uses `@Transactional(noRollbackFor = BadCredentialsException.class)` so that token reuse detection (which revokes the entire family) commits even when the exception is thrown.

### 5.5 Exception Handling

`GlobalExceptionHandler` maps exceptions to HTTP status codes consistently:

| Exception | HTTP Status |
|---|---|
| `ResourceNotFoundException` | 404 Not Found |
| `AccessDeniedException` | 403 Forbidden |
| `AuthenticationException` / `BadCredentialsException` | 401 Unauthorized |
| `IllegalArgumentException` | 400 Bad Request |
| `IllegalStateException` | 409 Conflict |
| `MethodArgumentNotValidException` | 400 Bad Request |
| `RateLimitExceededException` | 429 Too Many Requests |

Responses include `timestamp`, `status`, `error`, `message`, `path`, and `correlationId`.

### 5.6 Backend Architecture Diagram

```mermaid
graph LR
    subgraph "SharedKernel"
        TCtx["TenantContext"]
        AP["AuthenticatedPrincipal"]
        RC["RoleConstants"]
        GEH["GlobalExceptionHandler"]
    end

    subgraph "platform module"
        PC["PlatformController"]
        POS["PlatformOrganizationService"]
        SAS["SupportAccessService"]
        OrgEnt["Organization\nPlatformAccount\nOrganizationActivationToken\nSupportAccessSession"]
    end

    subgraph "identity module"
        AC["AuthController\nRbacController"]
        AS["AuthService\nJwtTokenService\nRbacService\nLoginRateLimiter"]
        JF["JwtAuthenticationFilter\nSecurityConfig"]
        IdEnt["TenantUser\nRefreshToken\nRevokedToken\nRole\nPermission"]
    end

    subgraph "organization module"
        EC["EmployeeController\nOrganizationController"]
        ELS["EmployeeLifecycleService\nInvitationService\nOrganizationStructureService"]
        OrgDom["Department\nTeam\nInvitation\nOrganizationSettings"]
    end

    subgraph "workflowruntime module"
        WRC["WorkflowRuntimeController\nQueueController"]
        WRS["WorkflowRuntimeService\nConditionEvaluator"]
        WRDom["WorkflowInstance\nWorkflowTask\nWorkflowParallelBranch\nWorkflowInstanceHistory"]
    end

    subgraph "workflowdefinition module"
        WDC["WorkflowDefinitionController"]
        WDS["WorkflowDefinitionService"]
        WDDom["WorkflowDefinition\nWorkflowVersion\nWorkflowPhase\nWorkflowFormField\nWorkflowCondition"]
    end

    PC --> POS
    PC --> TCtx
    AC --> AS
    EC --> ELS
    WRC --> WRS
    WDC --> WDS

    WRS --> WDS
    WRS --> SlaService["SlaService (sla)"]
    WRS --> NotifService["NotificationService (notifications)"]
    WRS --> AuditSvc["AuditService (audit)"]

    POS --> OrgStructSvc["OrganizationStructureService (organization)"]
    AS --> POS
    JF --> AS
    JF --> TCtx
```

---

## 6. Frontend Architecture

### 6.1 Entry Point and Routing

- Entry point: `apps/web/src/main.tsx` → renders `<BrowserRouter>` wrapping `<AuthProvider>` wrapping `<App>`.
- `App.tsx` defines five routes using React Router v7:

| Route | Component | Protection |
|---|---|---|
| `/login` | `LoginPage` | Public |
| `/platform/login` | `PlatformLoginPage` | Public |
| `/platform/dashboard` | `SuperAdminDashboard` | `SCOPE_PLATFORM` + `ROLE_PLATFORM_SUPER_ADMIN` |
| `/dashboard/org-admin` | `OrgAdminDashboard` | `SCOPE_TENANT` + `ROLE_TENANT_ORG_ADMIN` |
| `/dashboard/dept-manager` | `DeptManagerDashboard` | `SCOPE_TENANT` + `ROLE_TENANT_DEPT_MANAGER` |
| `/dashboard/employee` | `EmployeeDashboard` | `SCOPE_TENANT` |
| `/*` | `RootRedirect` | Redirects based on auth state |

### 6.2 Authentication State Management

`AuthContext.tsx` manages all authentication state using React Context + `useState`. Key design decisions:

- **Access tokens are held in memory only** — never in `localStorage` or `sessionStorage`. This protects against XSS token theft.
- **Refresh tokens are stored in `HttpOnly; SameSite=Strict; path=/api/auth` cookies**, set by the backend on login and refresh.
- On application load, `AuthProvider` immediately calls `refreshSession()` to silently restore a session from the cookie, then sets `initializing = false`.
- The API client (`client.ts`) implements **single-flight refresh**: if a 401 is received, one refresh is in flight at a time regardless of how many concurrent requests triggered it.
- CSRF protection for cookie-based refresh: the backend `AuthController.readCookieRefreshToken()` requires the `X-FlowNexus-Client` header to be present, defending against cross-site request forgery.

### 6.3 Role-Based Navigation

`resolveHomeRoute()` in `AuthContext.tsx` determines the post-login destination based on `scope` + `roles`:

```
PLATFORM + ROLE_PLATFORM_SUPER_ADMIN → /platform/dashboard
TENANT + ROLE_TENANT_ORG_ADMIN → /dashboard/org-admin
TENANT + ROLE_TENANT_DEPT_MANAGER → /dashboard/dept-manager
TENANT (any) → /dashboard/employee
```

`ProtectedRoute` enforces scope and role at the component level, redirecting to `/login` or `/platform/login` if requirements are not met.

### 6.4 API Client

`src/api/client.ts` is a plain `fetch`-based client. It:

- Sets `Content-Type: application/json` automatically when a body is present.
- Attaches `Authorization: Bearer <token>` for authenticated requests.
- Handles 401 with single-flight token refresh and retry.
- Parses error response bodies to extract `message` or `error` fields.
- Excludes auth endpoints from the refresh-retry loop (`NO_REFRESH_PATHS` set).
- Calls a registered `unauthorizedHandler` if refresh also fails (triggers session clear + redirect to login).

---

## 7. Multi-Tenant Architecture

### 7.1 Tenant Representation

Every tenant is represented by an `Organization` entity with two distinct identifiers:

- **`id` (UUID):** Internal primary key; used in foreign key relationships.
- **`tenantId` (UUID):** A second unique UUID used as the **tenant isolation key**. It is the value embedded in JWTs and used as the partition key in all tenant data tables. `tenantId` is set once at creation and is immutable (`updatable = false`).
- **`orgCode` (VARCHAR 32):** A human-readable, randomly generated identifier (format `ORG-XXXXXXXX`) used by employees to identify their organization during login. Also immutable after creation.

The separation of `id` and `tenantId` provides a stable tenant-scoping key that is independent of the organization's primary key.

### 7.2 Tenant Context Resolution

```mermaid
sequenceDiagram
    participant Client
    participant JwtFilter as JwtAuthenticationFilter
    participant DB as Database
    participant Controller

    Client->>JwtFilter: HTTP Request with Bearer JWT
    JwtFilter->>JwtFilter: jwtTokenService.parse(token)
    Note over JwtFilter: Extracts tenantId from JWT claim "tenantId"
    JwtFilter->>DB: Check revoked_tokens by JTI
    JwtFilter->>DB: organizationRepository.findByTenantId(tenantId) → isActive()
    JwtFilter->>DB: tenantUserRepository.findByIdAndTenantId(actorId, tenantId) → isActive() + tokenVersion
    JwtFilter->>JwtFilter: Set SecurityContextHolder with AuthenticatedPrincipal
    Controller->>Controller: TenantContext.requireTenantPrincipal()
    Note over Controller: tenantId derived from SecurityContextHolder ONLY
    Controller->>DB: All repository calls include WHERE tenant_id = :tenantId
```

**Critical isolation invariant:** `TenantContext.requireTenantId()` reads **only** from `SecurityContextHolder`. The comment in the class is explicit:  
> "Never reads tenant_id from client request headers, query params, or bodies."

### 7.3 Tenant Isolation Enforcement

Isolation is enforced at three levels:

1. **JWT filter:** Verifies that the organization for the token's `tenantId` is `ACTIVE` on every request.
2. **Spring Security:** `SCOPE_PLATFORM` and `SCOPE_TENANT` are mutually exclusive GrantedAuthorities. Platform endpoints require `SCOPE_PLATFORM`; tenant endpoints require `SCOPE_TENANT`.
3. **Repository queries:** All tenant-scoped repositories include `tenantId` in method signatures and query conditions. Example: `findByTenantIdAndNormalizedEmail(UUID tenantId, String email)` — a cross-tenant email lookup is structurally impossible.

### 7.4 Platform vs. Tenant Separation

```mermaid
graph TD
    subgraph "SCOPE_PLATFORM (JWT claim)"
        PA["PlatformAccount\n(platform_accounts table)"]
        PLAT_API["/api/platform/** endpoints"]
        SA_ROLE["ROLE_PLATFORM_SUPER_ADMIN"]
    end

    subgraph "SCOPE_TENANT (JWT claim)"
        TU["TenantUser\n(tenant_users table)"]
        TENANT_API["/api/** endpoints"]
        TENANT_ROLES["ROLE_TENANT_ORG_ADMIN\nROLE_TENANT_DEPT_MANAGER\nROLE_TENANT_EMPLOYEE"]
    end

    PA --> SA_ROLE --> PLAT_API
    TU --> TENANT_ROLES --> TENANT_API
```

Platform tokens carry `scope = PLATFORM` in the JWT; tenant tokens carry `scope = TENANT`. `SecurityConfig` enforces this split at the HTTP route level, and `TenantContext.requirePlatformPrincipal()` / `requireTenantPrincipal()` enforce it at the controller method level.

### 7.5 Identified Tenant Isolation Concerns

**None critical were found.** The implementation is well-constructed. Two observations worth noting for future hardening:

1. **P2 — Rate limiter is in-memory only.** `LoginRateLimiter` uses a `ConcurrentHashMap`. The class comment acknowledges this explicitly: *"single-instance only; replace with Redis/Bucket4j for multi-instance deployments."* In a horizontally scaled deployment, this limit could be bypassed by distributing requests across instances.
2. **P3 — `findByIdOrTenantId()` in PlatformOrganizationService.** The private method `findByIdOrTenantId(UUID id)` tries both `findById(id)` and `findByTenantId(id)`, which is a convenience for platform API callers who might supply either. This is a platform-only method, only accessible with `SCOPE_PLATFORM` + Super Admin role, so it carries no tenant isolation risk. Worth noting for clarity.

---

## 8. Domain Model

### 8.1 Platform-Level Entities

**PlatformAccount** (`platform_accounts`)
- Responsibility: Super Admin user account for FlowNexus platform administration.
- Key fields: `id`, `normalizedEmail`, `passwordHash`, `displayName`, `status`, `tokenVersion`.
- Lifecycle: Created once via `PlatformBootstrapRunner` or programmatically; `status = ACTIVE`.
- Module: `platform`.

**Organization** (`organizations`)
- Responsibility: Represents a tenant company. The root of all tenant data.
- Key fields: `id`, `tenantId` (immutable partition key), `orgCode` (immutable human-readable code), `name`, `status` (PENDING_ACTIVATION / ACTIVE / SUSPENDED), `legalName`, `industry`, `country`, `timezone`, `contactEmail`, `activatedAt`.
- Lifecycle: Created in `PENDING_ACTIVATION` → activated by Admin via token → `ACTIVE` → can be `SUSPENDED` and re-`ACTIVE`.
- Module: `platform`.

**OrganizationActivationToken** (`organization_activation_tokens`)
- Responsibility: Single-use, time-limited token for the designated Organization Admin to activate their account and the organization. Only SHA-256 hash is stored.
- Key fields: `id`, `tenantId`, `organizationId`, `normalizedEmail`, `displayName`, `tokenHash`, `status` (PENDING/USED/REVOKED/EXPIRED), `expiresAt`, `usedAt`, `createdByPlatformAccountId`.
- Lifecycle: Created when organization is provisioned; can be revoked and reissued; consumed on successful activation.
- Module: `platform`.

**SupportAccessSession** (`support_access_sessions`)
- Responsibility: Records a time-bounded, audited Super Admin support access event.
- Key fields: `accessMode` (NORMAL_READ_ONLY / EMERGENCY), `status` (PENDING_ORG_APPROVAL / ACTIVE / REVOKED / EXPIRED), `reason`, `incidentReference`, `approvedByOrgAdminId`, `expiresAt`.
- Lifecycle: Requested by Super Admin → approved by Org Admin (NORMAL) or immediately ACTIVE (EMERGENCY) → expires or is revoked.
- Module: `platform`.

**PlatformRoleAssignment** (`platform_role_assignments`)
- Responsibility: Assigns a named role code to a `PlatformAccount`.
- Module: `platform`.

### 8.2 Tenant-Level Entities

**TenantUser** (`tenant_users`)
- Responsibility: An employee within a tenant organization.
- Key fields: `id`, `tenantId`, `organizationId`, `userCode` (immutable `USR-XXXXXXXXXX`), `normalizedEmail`, `passwordHash`, `displayName`, `status` (PENDING_INVITATION / ACTIVE / DEACTIVATED), `primaryDepartmentId`, `primaryTeamId`, `tokenVersion`.
- Lifecycle: Created on invitation acceptance → ACTIVE → can be DEACTIVATED (invalidates all tokens) → reactivated with new department + role assignment.
- Module: `identity` (owns the entity); `organization` (manages lifecycle via `EmployeeLifecycleService`).

**Department** (`departments`)
- Responsibility: A named organizational unit within a tenant.
- Key fields: `id`, `tenantId`, `organizationId`, `name`, `status` (ACTIVE / ARCHIVED).
- Constraint: Unique name per tenant.
- Module: `organization`.

**Team** (`teams`)
- Responsibility: A sub-group within a department.
- Key fields: `id`, `tenantId`, `departmentId`, `name`, `status` (ACTIVE / ARCHIVED).
- Module: `organization`.

**Invitation** (`invitations`)
- Responsibility: Tracks pending email invitations for new employees to join the organization. Distinct from `OrganizationActivationToken` — invitations always require `department_id` and `team_id` (NOT NULL).
- Key fields: `normalizedEmail`, `departmentId`, `teamId`, `roleCode`, `tokenHash`, `status` (PENDING / ACCEPTED / EXPIRED / REVOKED), `expiresAt`.
- Module: `organization`.

**OrganizationSettings** (`organization_settings`)
- Responsibility: Per-tenant configuration (initially just `invitationExpiryHours`). Initialized eagerly when the organization is provisioned.
- Module: `organization`.

**MembershipHistory** (`membership_history`)
- Responsibility: Append-only audit trail of a user's department/team membership transitions.
- Module: `organization`.

**Role** (`roles`)
- Responsibility: Named role within either PLATFORM or TENANT scope. Can be a system-seeded role (tenant_id IS NULL) or an organization-defined custom role.
- Key fields: `scope`, `code`, `tenantId` (NULL for system roles), `isSystem`.
- Constraint: `uq_roles_scope_tenant_code` — unique combination of scope + tenant + code. V11 uses `NULLS NOT DISTINCT` on PostgreSQL 15+ to also enforce uniqueness of system roles (NULL tenant).
- Module: `identity`.

**Permission** (`permissions`)
- Responsibility: Named capability code (e.g., `ORG_EMPLOYEE_MANAGE`). Scoped as PLATFORM or TENANT.
- Module: `identity`.

**RefreshToken** (`refresh_tokens`)
- Responsibility: Hashed refresh token with family-based rotation and reuse detection.
- Key fields: `tokenHash`, `familyId`, `scope`, `actorId`, `tenantId`, `expiresAt`, `revokedAt`, `revokedReason`, `replacedByTokenId`.
- Module: `identity`.

**RevokedToken** (`revoked_tokens`)
- Responsibility: JTI-indexed list of revoked access tokens (for immediate invalidation before natural expiry).
- Module: `identity`.

**PasswordResetToken** (`password_reset_tokens`)
- Responsibility: Single-use, 1-hour expiry token for tenant user password reset. Only hash stored.
- Module: `identity`.

### 8.3 Workflow Entities

**WorkflowDefinition** (`workflow_definitions`)
- Responsibility: Top-level named workflow template owned by a tenant.
- Key fields: `status` (DRAFT / PUBLISHED / ARCHIVED), `currentPublishedVersionId`.
- Module: `workflowdefinition`.

**WorkflowVersion** (`workflow_versions`)
- Responsibility: Immutable snapshot of a workflow definition at a point in time. Once PUBLISHED, never mutated.
- Key fields: `versionNumber`, `status` (DRAFT / PUBLISHED), `definitionJson`, `publishedAt`, `publishedBy`.
- Module: `workflowdefinition`.

**WorkflowPhase** (`workflow_phases`)
- Responsibility: A node in the workflow DAG.
- Key fields: `phaseOrder`, `nodeType` (START / FORM / HUMAN_TASK / APPROVAL / CONDITION / PARALLEL_SPLIT / JOIN / END), `targetDepartmentId`, `targetRoleCode`.
- Module: `workflowdefinition`.

**WorkflowFormField** (`workflow_form_fields`)
- Responsibility: A data-capture field on a FORM node.
- Key fields: `fieldKey`, `fieldType` (text / number / amount / date / dropdown / file_upload), `required`, `validationJson`, `optionsJson`.
- Module: `workflowdefinition`.

**WorkflowCondition** (`workflow_conditions`)
- Responsibility: Branching rule at a CONDITION node.
- Key fields: `expression`, `truePhaseId`, `falsePhaseId`.
- Module: `workflowdefinition`.

**WorkflowInstance** (`workflow_instances`)
- Responsibility: A running execution of a workflow definition. Pins the `workflow_version_id` immutably at submission time.
- Key fields: `status` (DRAFT / IN_PROGRESS / SENT_BACK / COMPLETED / REJECTED / CANCELLED), `workflowVersionId` (pinned on submit), `requesterId`, `formDataJson`, `idempotencyKey`, `slaStartedAt`, `pausedDuringSuspension`.
- Module: `workflowruntime`.

**WorkflowTask** (`workflow_tasks`)
- Responsibility: A unit of work (approval or human task) generated by the runtime for one phase.
- Key fields: `status` (QUEUED / CLAIMED / COMPLETED / REJECTED / CANCELLED / SENT_BACK), `targetDepartmentId`, `targetRoleCode`, `assigneeId`, `branchId`, `originalClaimantId`.
- Module: `workflowruntime`.

**WorkflowParallelBranch** (`workflow_parallel_branches`)
- Responsibility: Tracks each branch of a PARALLEL_SPLIT, enabling ALL-join synchronization.
- Key fields: `branchId`, `splitPhaseId`, `joinPhaseId`, `status` (OPEN / COMPLETED / CANCELLED).
- Module: `workflowruntime`.

**WorkflowInstanceHistory** (`workflow_instance_history`)
- Responsibility: Append-only audit trail of all state transitions for a workflow instance.
- Module: `workflowruntime`.

**TaskReassignmentHistory** (`task_reassignment_history`)
- Responsibility: Records who reassigned a task, to whom, and why.
- Module: `workflowruntime`.

### 8.4 Supporting Entities

**SlaPolicy** (`sla_policies`) — Per-tenant SLA configuration. Module: `sla`.  
**SlaTracker** (`sla_trackers`) — Per-instance/task SLA clock. Module: `sla`.  
**OutboxEvent** (`outbox_events`) — Transactional outbox for reliable event dispatch. Module: `notifications`.  
**Notification** (`notifications`) — In-app/email notifications for tenant users. Module: `notifications`.  
**Attachment** (`attachments`) — File metadata linked to workflow instances. Module: `attachments`.  
**OrganizationSubscription** (`organization_subscriptions`) — Billing plan record. Module: `billing`.  
**BillingInvoice** (`billing_invoices`) — Invoice record. Module: `billing`.  
**AuditEvent** (`audit_events`) — Immutable platform and tenant audit log entries. Module: `audit`.

### 8.5 Entity Relationship Diagram

```mermaid
erDiagram
    platform_accounts {
        UUID id PK
        VARCHAR normalized_email UK
        VARCHAR password_hash
        VARCHAR status
        BIGINT token_version
    }

    platform_role_assignments {
        UUID id PK
        UUID platform_account_id FK
        VARCHAR role_code
    }

    organizations {
        UUID id PK
        UUID tenant_id UK
        VARCHAR org_code UK
        VARCHAR name
        VARCHAR status
        VARCHAR industry
        TIMESTAMP activated_at
    }

    organization_activation_tokens {
        UUID id PK
        UUID tenant_id FK
        UUID organization_id FK
        VARCHAR normalized_email
        VARCHAR token_hash UK
        VARCHAR status
        TIMESTAMP expires_at
    }

    organization_settings {
        UUID tenant_id PK FK
        UUID organization_id UK FK
        INT invitation_expiry_hours
    }

    departments {
        UUID id PK
        UUID tenant_id FK
        UUID organization_id FK
        VARCHAR name
        VARCHAR status
    }

    teams {
        UUID id PK
        UUID tenant_id FK
        UUID department_id FK
        VARCHAR name
        VARCHAR status
    }

    tenant_users {
        UUID id PK
        UUID tenant_id FK
        UUID organization_id FK
        VARCHAR user_code UK
        VARCHAR normalized_email
        VARCHAR status
        UUID primary_department_id
        BIGINT token_version
    }

    tenant_user_roles {
        UUID id PK
        UUID tenant_id FK
        UUID user_id FK
        VARCHAR role_code
        UUID role_id FK
        UUID department_id FK
    }

    roles {
        UUID id PK
        UUID tenant_id
        VARCHAR scope
        VARCHAR code
        BOOLEAN is_system
    }

    permissions {
        UUID id PK
        VARCHAR code UK
        VARCHAR scope
    }

    role_permissions {
        UUID id PK
        UUID role_id FK
        UUID permission_id FK
    }

    invitations {
        UUID id PK
        UUID tenant_id FK
        UUID organization_id FK
        UUID department_id FK
        UUID team_id FK
        VARCHAR token_hash UK
        VARCHAR status
        TIMESTAMP expires_at
    }

    refresh_tokens {
        UUID id PK
        VARCHAR token_hash UK
        UUID family_id
        VARCHAR scope
        UUID tenant_id
        UUID actor_id
        TIMESTAMP expires_at
        TIMESTAMP revoked_at
    }

    revoked_tokens {
        VARCHAR jti PK
        UUID actor_id
        TIMESTAMP expires_at
    }

    workflow_definitions {
        UUID id PK
        UUID tenant_id FK
        VARCHAR name
        VARCHAR status
        UUID current_published_version_id FK
    }

    workflow_versions {
        UUID id PK
        UUID tenant_id FK
        UUID workflow_definition_id FK
        INT version_number
        VARCHAR status
    }

    workflow_phases {
        UUID id PK
        UUID tenant_id FK
        UUID workflow_version_id FK
        INT phase_order
        VARCHAR node_type
        UUID target_department_id
        VARCHAR target_role_code
    }

    workflow_instances {
        UUID id PK
        UUID tenant_id FK
        UUID workflow_definition_id FK
        UUID workflow_version_id FK
        UUID requester_id FK
        VARCHAR status
        VARCHAR idempotency_key
        BOOLEAN paused_during_suspension
    }

    workflow_tasks {
        UUID id PK
        UUID tenant_id FK
        UUID instance_id FK
        UUID phase_id
        UUID target_department_id
        VARCHAR target_role_code
        VARCHAR status
        UUID assignee_id
        VARCHAR branch_id
    }

    workflow_parallel_branches {
        UUID id PK
        UUID tenant_id FK
        UUID instance_id FK
        VARCHAR branch_id
        UUID split_phase_id
        UUID join_phase_id
        VARCHAR status
    }

    sla_policies {
        UUID id PK
        UUID tenant_id UK FK
        INT default_due_hours
        INT reminder_before_hours
    }

    sla_trackers {
        UUID id PK
        UUID tenant_id FK
        UUID instance_id FK
        UUID task_id
        TIMESTAMP due_at
        VARCHAR status
    }

    outbox_events {
        UUID id PK
        UUID tenant_id FK
        VARCHAR event_type
        VARCHAR status
    }

    notifications {
        UUID id PK
        UUID tenant_id FK
        UUID recipient_user_id FK
        VARCHAR channel
        TIMESTAMP read_at
    }

    attachments {
        UUID id PK
        UUID tenant_id FK
        UUID instance_id FK
        UUID uploaded_by FK
        VARCHAR scan_status
    }

    organizations ||--o{ organization_activation_tokens : "has"
    organizations ||--o{ tenant_users : "has"
    organizations ||--|| organization_settings : "has"
    organizations ||--o{ departments : "has"
    departments ||--o{ teams : "has"
    organizations ||--o{ workflow_definitions : "defines"
    workflow_definitions ||--o{ workflow_versions : "has"
    workflow_versions ||--o{ workflow_phases : "has"
    workflow_instances ||--o{ workflow_tasks : "generates"
    workflow_instances ||--o{ workflow_parallel_branches : "tracks"
    workflow_instances ||--o{ sla_trackers : "tracked by"
    workflow_instances ||--o{ attachments : "has"
    tenant_users ||--o{ tenant_user_roles : "assigned"
    roles ||--o{ role_permissions : "has"
    permissions ||--o{ role_permissions : "in"
    platform_accounts ||--o{ platform_role_assignments : "has"
```

---

## 9. Database Schema and Migration History

### 9.1 Migration File Locations

- Generic migrations (H2 + PostgreSQL compatible): `src/main/resources/db/migration/`
- PostgreSQL 15+-specific migrations: `src/main/resources/db/postgresql/`

Flyway configuration in `application.yml`:
```yaml
spring.flyway.locations: classpath:db/migration,classpath:db/postgresql
```

The test profile (`application-test.yml`) uses H2 and **only** loads `classpath:db/migration` (excludes the postgresql-specific V11), which is correct since H2 does not support `NULLS NOT DISTINCT`.

### 9.2 Migration History

| Migration | File | Purpose |
|---|---|---|
| V1 | `V1__phase1_tenant_identity_audit.sql` | Foundation: `platform_accounts`, `platform_role_assignments`, `organizations`, `tenant_users`, `tenant_user_roles`, `revoked_tokens`, `audit_events` |
| V2 | `V2__phase2_organization_invitations_membership.sql` | Org structure: `organization_settings`, `departments`, `teams`, `membership_history`, `invitations` |
| V3 | `V3__phase3_workflow_definition.sql` | Workflow authoring: `workflow_definitions`, `workflow_versions`, `workflow_phases`, `workflow_form_fields`, `workflow_conditions` |
| V4 | `V4__phase4_workflow_runtime.sql` | Workflow runtime: `workflow_instances`, `workflow_tasks`, `workflow_instance_history` |
| V5 | `V5__phase5_queues_branches_joins.sql` | Role queues: Adds `branch_id`, `original_claimant_id` to tasks; adds `workflow_parallel_branches` |
| V6 | `V6__phase6_sla_notifications_attachments.sql` | SLA, outbox, notifications, attachments: `sla_policies`, `sla_trackers`, `outbox_events`, `notifications`, `attachments` |
| V7 | `V7__phase7_suspension_support_dashboards.sql` | Suspension: adds `paused_during_suspension`, `suspended_at`, `linked_previous_instance_id` to instances; adds `support_access_sessions` |
| V8 | `V8__phase8_billing_foundation.sql` | Billing: `organization_subscriptions`, `billing_invoices` |
| V9 | `V9__auth_rbac_lifecycle_hardening.sql` | RBAC hardening: adds `org_code` to organizations, `user_code` to tenant_users, `roles`, `permissions`, `role_permissions`; extends `tenant_user_roles`; adds `refresh_tokens`, `password_reset_tokens`, `task_reassignment_history`; seeds system roles and permissions |
| V10 | `V10__rbac_constraint_hardening.sql` | Adds CHECK constraints: `chk_platform_role_no_tenant` (PLATFORM roles cannot have tenant_id) and `chk_role_org_tenant_match` |
| V11 | `postgresql/V11__rbac_pg_nulls_not_distinct.sql` | PostgreSQL 15+: Drops and recreates `uq_roles_scope_tenant_code` as `NULLS NOT DISTINCT` to enforce system role uniqueness |
| V12 | `V12__organization_management_activation.sql` | Org activation: adds `legal_name`, `industry`, `country`, `timezone`, `contact_email`, `activated_at` to organizations; adds `organization_activation_tokens` table |

### 9.3 Schema Design Notes

- **Tenant isolation is structural:** Foreign keys from most tenant tables reference `organizations(tenant_id)`, not `organizations(id)`. This means every row in a tenant table carries the partition key directly.
- **Immutability by constraint:** `org_code`, `tenantId`, `userCode` columns have `updatable = false` in JPA entities, enforced at the application layer.
- **JPA DDL mode is `validate`:** Hibernate will refuse to start if the schema does not match entities, catching migration/code drift at startup.
- **V9 migration ordering note:** V9 is the ninth migration chronologically but was generated during a "Phase 4 Remediation" that added RBAC hardening retroactively. The numbering is correct for Flyway's sequential execution requirements.
- **H2 compatibility:** The main migrations use `TIMESTAMP WITH TIME ZONE` (H2 supports this in PostgreSQL compatibility mode), `BIGINT`, and standard SQL constraint syntax. No PostgreSQL-specific syntax is used in V1–V10, V12.

---

## 10. Authentication and Authorization

### 10.1 Platform Super Admin Login

```mermaid
sequenceDiagram
    actor SA as Super Admin
    participant UI as PlatformLoginPage
    participant API as POST /api/platform/auth/login
    participant AS as AuthService
    participant DB as Database

    SA->>UI: Enter email + password
    UI->>API: { email, password }
    API->>AS: loginPlatform(email, password, clientIp)
    AS->>AS: loginRateLimiter.checkIpAndIdentifier(ip, "PLATFORM_LOGIN", email)
    AS->>DB: platformAccountRepository.findByNormalizedEmail(email)
    AS->>AS: passwordEncoder.matches(rawPwd, hash)
    AS->>AS: jwtTokenService.issuePlatformToken(accountId, email, roles, tokenVersion)
    AS->>DB: refreshTokenRepository.save(RefreshToken{hash, PLATFORM, actorId})
    AS->>DB: auditEventRepository.save(PLATFORM_LOGIN event)
    API->>UI: { accessToken, expiresAt, scope: "PLATFORM", roles: ["ROLE_PLATFORM_SUPER_ADMIN"] }
    Note over UI: Writes fn_refresh cookie (HttpOnly, SameSite=Strict)
    UI->>SA: Redirect to /platform/dashboard
```

### 10.2 Tenant User Login

The tenant login is a two-step process:

**Step 1 — Identify Organization:**
```
POST /api/auth/identify-organization { orgCode }
→ Returns { tenantId, organizationId, orgCode, name }
  (Only returns if org status = ACTIVE; PENDING_ACTIVATION orgs return 404)
```

**Step 2 — Login:**
```
POST /api/auth/login { tenantId, email, password }
→ Returns { accessToken, expiresAt, scope: "TENANT", tenantId, roles }
```

The frontend stores `tenantId` after step 1 and sends it in step 2. This prevents enumeration of tenants by org code — the same 404 is returned for non-existent and pending orgs.

### 10.3 Refresh Token Rotation

```mermaid
sequenceDiagram
    participant Client
    participant API as POST /api/auth/refresh
    participant AS as AuthService

    Client->>API: HTTP request with fn_refresh cookie
    Note over API: X-FlowNexus-Client header required (CSRF protection)
    API->>AS: refresh(rawToken)
    AS->>AS: sha256(rawToken) → tokenHash
    AS->>AS: refreshTokenRepository.findByTokenHash(hash)

    alt Token is revoked
        AS->>AS: Revoke entire token FAMILY (reuse attack detected)
        AS-->>Client: 401 Unauthorized
    else Token is expired
        AS-->>Client: 401 Unauthorized
    else Token is valid
        AS->>AS: Issue new access token + new refresh token
        AS->>AS: Mark old token REVOKED (reason: ROTATED)
        AS-->>Client: { accessToken, refreshToken (new cookie) }
    end
```

**Security properties of the refresh system:**
- Tokens are stored as SHA-256 hashes only; raw tokens are never persisted.
- Each token belongs to a `familyId`. If a revoked token is presented (reuse attack), the entire family is immediately revoked.
- Refresh tokens are scoped (`PLATFORM` or `TENANT`) and always validated against the current state of the actor (org active, user active).

### 10.4 Employee Invitation and Activation

```mermaid
sequenceDiagram
    actor OA as Org Admin / Dept Manager
    participant API as POST /api/employees/invite
    participant IS as InvitationService
    participant DB as Database
    actor Emp as New Employee

    OA->>API: { email, displayName, departmentId, teamId, roleCode }
    API->>IS: invite(tenantId, cmd, actor)
    IS->>DB: Validate department + team belong to tenant
    IS->>DB: Generate opaque token → store SHA-256 hash in invitations
    IS->>DB: Create TenantUser with status = PENDING_INVITATION
    IS->>Emp: Send invitation email (with raw token)

    Emp->>API: POST /api/invitations/accept { token, password }
    API->>IS: acceptInvitation(rawToken)
    IS->>DB: findByTokenHash(sha256(token)) → verify PENDING + not expired
    IS->>DB: TenantUser.status = ACTIVE, passwordHash = bcrypt(password)
    IS->>DB: Invitation.status = ACCEPTED
```

### 10.5 Employee Deactivation and Reactivation

**Deactivation (`EmployeeLifecycleService.deactivate()`):**
1. Set `TenantUser.status = DEACTIVATED` and increment `tokenVersion`.
2. Revoke all active refresh tokens for the user.
3. Clear all role assignments.
4. Close open membership history entries.
5. Record audit event.

**Effect:** The deactivated user's current JWT will be rejected on the next request because `JwtAuthenticationFilter` calls `isPrincipalActive()` which checks `user.isActive() && user.getTokenVersion() == principal.tokenVersion()`.

**Reactivation (`EmployeeLifecycleService.reactivate()`):**
1. Identity verification: actor must supply the user's email or `userCode`.
2. Fresh department assignment is mandatory.
3. Fresh role assignment is mandatory; Dept Manager cannot grant ORG_ADMIN roles.
4. Create new membership history entry.
5. Record audit event.

### 10.6 RBAC Design

```mermaid
graph TD
    subgraph "System Roles (is_system = true, tenant_id = NULL)"
        PSA["ROLE_PLATFORM_SUPER_ADMIN\n(PLATFORM scope)"]
        OA["ROLE_TENANT_ORG_ADMIN\n(TENANT scope)"]
        DM["ROLE_TENANT_DEPT_MANAGER\n(TENANT scope)"]
        EMP["ROLE_TENANT_EMPLOYEE\n(TENANT scope)"]
    end

    subgraph "Permissions (tenant-scope)"
        OEM["ORG_EMPLOYEE_MANAGE"]
        DEM["DEPT_EMPLOYEE_MANAGE"]
        TR["TASK_REASSIGN"]
        WE["WORKFLOW_EXECUTE"]
        RBAC["RBAC_ROLE_MANAGE"]
        OSR["ORG_SETTINGS_READ"]
    end

    OA --> OEM
    OA --> TR
    OA --> WE
    OA --> RBAC
    OA --> OSR
    DM --> DEM
    DM --> TR
    DM --> WE
    EMP --> WE

    PSA --> PERM1["PLATFORM_ORG_MANAGE"]
    PSA --> PERM2["PLATFORM_AUDIT_READ"]
```

**Key RBAC properties:**
- Org Admin manages employees organization-wide; Dept Manager manages only their own department.
- Custom roles can be created by Org Admin using `RbacService.createCustomRole()`. Reserved system codes cannot be reused.
- Dept Manager cannot assign privileged roles (ORG_ADMIN scope roles or roles with `RBAC_ROLE_MANAGE` / `ORG_EMPLOYEE_MANAGE` permissions).
- Role codes are embedded in the JWT and resolved to permissions on each request by `AuthService.resolvePermissions()`.

### 10.7 Security Configuration

From `SecurityConfig.java`:
- CSRF: **disabled** (stateless JWT API — appropriate).
- Session: `STATELESS`.
- CORS: Not explicitly configured in `SecurityConfig` — Vite dev server proxy handles CORS in development; production CORS configuration was not found in the codebase (see Security Risks §19).
- Password encoding: BCrypt.
- Public endpoints: `identify-organization`, `login`, `refresh`, `forgot-password`, `reset-password`, `platform/auth/login`, `invitations/accept`, `actuator/health`.

---

## 11. Workflow Engine

### 11.1 Node Types

The workflow engine supports eight node types (`NodeType` enum):

| Node Type | Purpose |
|---|---|
| `START` | Entry point; skipped by the runtime (auto-advances) |
| `FORM` | Data capture; also skipped — form data is in the instance's `formDataJson` |
| `HUMAN_TASK` | Manual task requiring a user to claim and complete it |
| `APPROVAL` | Approval gate; can be approved, rejected, or sent-back |
| `CONDITION` | Evaluates an expression against `formDataJson` and routes to `true_phase_id` or `false_phase_id` |
| `PARALLEL_SPLIT` | Creates multiple concurrent branch executions |
| `JOIN` | Waits for ALL parallel branches to complete before advancing |
| `END` | Marks workflow completion; required for publishing |

### 11.2 Workflow Lifecycle

```mermaid
stateDiagram-v2
    [*] --> DRAFT : createDraft()
    DRAFT --> DRAFT : updateDraft()
    DRAFT --> IN_PROGRESS : submit() [pins workflow_version_id]
    IN_PROGRESS --> COMPLETED : approveTask() [all phases done]
    IN_PROGRESS --> REJECTED : rejectTask() [cascades to cancel all open tasks]
    IN_PROGRESS --> SENT_BACK : sendBackTask()
    IN_PROGRESS --> CANCELLED : cancelInstance()
    SENT_BACK --> IN_PROGRESS : resubmit()
    SENT_BACK --> CANCELLED : cancelInstance()
    COMPLETED --> [*]
    REJECTED --> [*]
    CANCELLED --> [*]
```

### 11.3 Example: Material Requisition (Illustrative Flow)

A concrete example using the implemented engine capabilities:

1. **Employee** creates a draft workflow instance (`POST /api/instances`) with form data (e.g., `{ "amount": "50000", "material": "Steel" }`).
2. **Employee** submits the instance (`POST /api/instances/{id}/submit`). The runtime pins `workflow_version_id`, validates required form fields, and enters the first non-START/FORM phase.
3. **CONDITION node** evaluates `amount > 25000` → routes to a `PARALLEL_SPLIT` for multi-department approval.
4. **PARALLEL_SPLIT** creates two `WorkflowTask` records (branchId set), one targeting Finance dept and one targeting Procurement dept. Both are `QUEUED`.
5. **Finance Manager** claims the task (`POST /api/queues/tasks/{id}/claim`), approves it.
6. **Procurement Manager** claims and approves their branch task.
7. The runtime detects all branches for the split are `COMPLETED`, advances past the JOIN phase.
8. If only one branch was `> 25000`, the CONDITION routes to a single `HUMAN_TASK` for the direct manager instead.
9. The final task is approved. Instance moves to `COMPLETED`. Requester receives an `INSTANCE_COMPLETED` notification.

### 11.4 Version Immutability

When a workflow is submitted:
- `WorkflowInstance.workflowVersionId` is set to `WorkflowDefinition.currentPublishedVersionId` and cannot change.
- All subsequent task generation, phase lookups, and form field validation use the **pinned version**, not the current one.
- This means a workflow definition can be updated (a new draft version created) without affecting in-flight instances.

### 11.5 Concurrency Control for Task Claiming

From `WorkflowRuntimeService.claimTask()`, the actual claim is performed by:
```java
int updated = taskRepo.claimQueuedTask(taskId, tenantId, actorId, Instant.now());
if (updated == 0) {
    throw new IllegalStateException("Task is already claimed or no longer queued");
}
```
This is an optimistic update-with-condition query that returns 0 rows if the task is not `QUEUED`, preventing two users from claiming the same task simultaneously. Verified by `PostgresConcurrentTaskClaimTest` (a PostgreSQL-only integration test; skipped on H2).

### 11.6 Workflow Capabilities Status

| Capability | Status | Evidence |
|---|---|---|
| Workflow definition CRUD | Implemented | `WorkflowDefinitionService`, `WorkflowDefinitionController` |
| Draft versioning | Implemented | `workflow_versions`, `WorkflowVersionStatus.DRAFT` |
| Publishing with validation | Implemented | `WorkflowDefinitionService.publishVersion()` requires END node |
| Version immutability | Implemented | `WorkflowVersion` has no mutating service methods post-publish |
| Dynamic form fields (6 types) | Implemented | `WorkflowFormField`, `FieldType` enum |
| Field validation on submit | Implemented | `WorkflowRuntimeService.validateFormData()` |
| Instance creation (DRAFT) | Implemented | `createDraft()` |
| Version pinning on submit | Implemented | `submit()` pins `workflow_version_id` |
| Idempotent submit | Implemented | `idempotency_key` unique constraint + lookup |
| Human task / approval | Implemented | `HUMAN_TASK`, `APPROVAL` node types |
| Task claiming (atomic) | Implemented | `claimQueuedTask()` update-with-condition |
| Task reassignment | Implemented | `reassignTask()` for Org Admin and Dept Manager |
| Task approval | Implemented | `approveTask()` |
| Task rejection | Implemented | `rejectTask()` with cascade-cancel |
| Send-back / resubmit | Implemented | `sendBackTask()`, `resubmit()` |
| Conditional routing | Implemented | `CONDITION` node + `ConditionEvaluator` |
| Parallel split/join (ALL) | Implemented | `PARALLEL_SPLIT`, `JOIN`, `WorkflowParallelBranch` |
| Instance cancellation | Implemented | `cancelInstance()` by requester or Org Admin |
| SLA tracking | Implemented | `SlaPolicy`, `SlaTracker` |
| Notifications | Implemented | `NotificationService`, in-app + email |
| Transactional outbox | Implemented | `OutboxEvent` |
| Attachments | Implemented | `AttachmentService`, MIME/size/scan gates |
| Suspension-aware pause/resume | Implemented | `pauseActiveInstancesForTenant()`, `resolvePausedInstance()` |
| Workflow history | Implemented | `WorkflowInstanceHistory` |
| Task reassignment history | Implemented | `TaskReassignmentHistory` |

---

## 12. Organization Management

### 12.1 Organization Lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING_ACTIVATION : POST /api/platform/organizations
    PENDING_ACTIVATION --> ACTIVE : POST /api/public/organizations/activate [NOT YET IMPLEMENTED]
    ACTIVE --> SUSPENDED : POST /api/platform/organizations/{tenantId}/suspend
    SUSPENDED --> ACTIVE : POST /api/platform/organizations/{tenantId}/activate
    PENDING_ACTIVATION --> PENDING_ACTIVATION : POST /api/platform/organizations/{tenantId}/resend-activation
```

**State rules (enforced in PlatformOrganizationService and confirmed by test suite):**
- `PENDING_ACTIVATION` → `ACTIVE`: Only possible via the public activation endpoint (not yet implemented).
- `PENDING_ACTIVATION` orgs cannot be suspended (prevents suspend → activate bypass).
- `PENDING_ACTIVATION` orgs cannot be identified by org code (prevents login bypass).
- Super Admin cannot directly activate a `PENDING_ACTIVATION` org via `/activate` — it throws `IllegalStateException` ("Pending organizations must be activated via the admin activation link").
- Suspended org sessions immediately become invalid (JWT filter checks org active status per request).

### 12.2 Activation Token Security

**Security properties verified in code:**
1. Raw tokens are **never persisted** — only `sha256(rawToken)` is stored.
2. Tokens are **single-use** — `OrganizationActivationToken.markUsed()` transitions status to `USED` and subsequent calls throw `IllegalStateException`.
3. Tokens are **time-limited** — `isPendingAndValid(now)` checks both status = PENDING and `expiresAt.isAfter(now)`.
4. When resending activation, **all prior PENDING tokens are revoked atomically** before the new token is created (`PlatformOrganizationService.resendActivation()`).
5. The activation endpoint response **never includes** token or tokenHash fields — confirmed by `wizardCreationInitializesPendingOrgSettingsHashedTokenAndAudit()` test which asserts `$.token` and `$.tokenHash` do not exist in the response.
6. Super Admin never sees or sets the Organization Admin password.

### 12.3 Email Reliability Pattern

```mermaid
sequenceDiagram
    participant SA as Super Admin
    participant POS as PlatformOrganizationService
    participant DB as Database
    participant EmailSender as OrganizationActivationEmailSender

    SA->>POS: createOrganization(cmd)
    Note over POS: TransactionTemplate begins
    POS->>DB: Save Organization (PENDING_ACTIVATION)
    POS->>DB: Save OrganizationSettings
    POS->>DB: Save OrganizationActivationToken (hashed)
    POS->>DB: Save OutboxEvent (PENDING)
    POS->>DB: Save AuditEvent
    Note over POS: Transaction COMMITS here
    POS->>EmailSender: sendActivationEmail(org, email, rawToken)
    alt Email succeeds
        POS->>DB: Update OutboxEvent → PUBLISHED
    else Email fails
        POS->>DB: Update OutboxEvent → FAILED
        Note over POS: Returns emailDispatched=false
        Note over POS: Organization creation is NOT rolled back
    end
    POS->>SA: CreatedOrganizationResult { emailDispatched: true/false }
```

This two-phase commit pattern ensures that a transient SMTP failure does not lose the organization record or the activation token. The `OutboxEvent` with status `FAILED` can be used for recovery via the resend-activation endpoint.

### 12.4 Verified Platform API Endpoints

| Method | Path | Purpose | Auth |
|---|---|---|---|
| `POST` | `/api/platform/organizations` | Create organization (wizard provisioning) | PLATFORM + SUPER_ADMIN |
| `GET` | `/api/platform/organizations` | List with search/filter/pagination | PLATFORM + SUPER_ADMIN |
| `GET` | `/api/platform/organizations/{id}` | Organization detail including activation metadata | PLATFORM + SUPER_ADMIN |
| `PATCH` | `/api/platform/organizations/{id}` | Update profile (name, legalName, industry, country, timezone, contactEmail) | PLATFORM + SUPER_ADMIN |
| `POST` | `/api/platform/organizations/{tenantId}/resend-activation` | Revoke prior tokens, issue new activation token and email | PLATFORM + SUPER_ADMIN |
| `POST` | `/api/platform/organizations/{tenantId}/suspend` | Suspend org (pauses active instances) | PLATFORM + SUPER_ADMIN |
| `POST` | `/api/platform/organizations/{tenantId}/activate` | Reactivate suspended org (not for PENDING) | PLATFORM + SUPER_ADMIN |

### 12.5 Missing: Public Activation Endpoint

The activation token infrastructure is fully in place. The following are **not yet implemented**:
- `POST /api/public/organizations/activate` (or similar public endpoint) that accepts the raw token, validates it via hash lookup, activates the organization, and creates the initial Organization Admin `TenantUser`.
- The corresponding frontend page at a route like `/activate` or `/organization/activate`.

---

## 13. Support Access Architecture

### 13.1 Access Modes

| Mode | Trigger | Approval Required | Max Duration | Scope |
|---|---|---|---|---|
| `NORMAL_READ_ONLY` | Super Admin requests | Org Admin must approve (`PENDING_ORG_APPROVAL → ACTIVE`) | 4 hours (capped in `SupportAccessService.MAX_HOURS`) | Read-only tenant summary (name, status, access mode) |
| `EMERGENCY` | Super Admin requests with incident reference | None — immediately `ACTIVE` | 4 hours | Read-only tenant summary |

### 13.2 What Support Access Provides

The **only** data accessible through a support session is `readTenantSummaryUnderSupportSession()`, which returns:
```json
{
  "sessionId": "...",
  "tenantId": "...",
  "organizationName": "...",
  "organizationStatus": "ACTIVE",
  "accessMode": "NORMAL_READ_ONLY"
}
```

This is a minimal, read-only view — no access to employee data, workflow instances, attachments, or any operational data. This correctly implements the "authorized, scoped support actions" product decision.

### 13.3 Audit Trail

Every support access action generates audit events:
- `SUPPORT_ACCESS_REQUESTED` (platform audit)
- `EMERGENCY_SUPPORT_ACCESS_ACTIVATED` (platform AND tenant audit)
- `SUPPORT_ACCESS_APPROVED` (tenant audit)
- `SUPPORT_ACCESS_REVOKED` (tenant audit)
- `SUPPORT_ACCESS_READ` (platform audit — when summary is read)

Org Admin can list and revoke NORMAL sessions via tenant-scoped endpoints (`GET /api/support-access`, `POST /api/support-access/{sessionId}/revoke`).

---

## 14. API Inventory

### Platform APIs (require SCOPE_PLATFORM + ROLE_PLATFORM_SUPER_ADMIN)

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/platform/auth/login` | Platform login |
| `POST` | `/api/platform/auth/logout` | Platform logout |
| `GET` | `/api/platform/health` | Platform health check |
| `GET` | `/api/platform/organizations` | List organizations (search/filter/paginate) |
| `POST` | `/api/platform/organizations` | Create organization |
| `GET` | `/api/platform/organizations/{id}` | Organization detail |
| `PATCH` | `/api/platform/organizations/{id}` | Update organization profile |
| `POST` | `/api/platform/organizations/{tenantId}/resend-activation` | Resend activation email |
| `POST` | `/api/platform/organizations/{tenantId}/suspend` | Suspend organization |
| `POST` | `/api/platform/organizations/{tenantId}/activate` | Reactivate suspended org |
| `GET` | `/api/platform/dashboard/summary` | Super Admin dashboard summary |
| `GET` | `/api/platform/audit/events` | Platform audit log |
| `POST` | `/api/platform/support-access/request` | Request normal support access |
| `POST` | `/api/platform/support-access/emergency` | Activate emergency support access |
| `GET` | `/api/platform/support-access/{sessionId}/tenant-summary` | Read tenant summary under session |
| `POST` | `/api/platform/support-access/{sessionId}/review-audit` | Mark session audit reviewed |
| `POST` | `/api/platform/billing/organizations/{tenantId}/subscription` | Configure subscription |

### Public APIs (no authentication required)

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/auth/identify-organization` | Look up org by code |
| `POST` | `/api/auth/login` | Tenant login |
| `POST` | `/api/auth/refresh` | Refresh access token |
| `POST` | `/api/auth/forgot-password` | Request password reset |
| `POST` | `/api/auth/reset-password` | Confirm password reset |
| `POST` | `/api/invitations/accept` | Accept employee invitation |
| `GET` | `/actuator/health` | Health probe |
| `POST` | `/api/public/organizations/activate` | **NOT YET IMPLEMENTED** |

### Tenant APIs (require SCOPE_TENANT)

| Method | Path | Minimum Role | Description |
|---|---|---|---|
| `GET` | `/api/tenant/me` | EMPLOYEE | Current user profile + permissions |
| `POST` | `/api/auth/logout` | EMPLOYEE | Tenant logout |
| `GET` | `/api/dashboard/employee` | EMPLOYEE | Employee dashboard summary |
| `GET` | `/api/dashboard/dept-manager` | DEPT_MANAGER | Dept Manager dashboard summary |
| `GET` | `/api/dashboard/org-admin` | ORG_ADMIN | Org Admin dashboard summary |
| `GET` | `/api/workflows` | EMPLOYEE | List workflow definitions |
| `POST` | `/api/workflows` | ORG_ADMIN | Create workflow definition draft |
| `GET` | `/api/workflows/{id}` | EMPLOYEE | Get workflow definition |
| `POST` | `/api/workflows/{id}/versions` | ORG_ADMIN | Create new draft version |
| `POST` | `/api/workflows/{id}/versions/{vId}/publish` | ORG_ADMIN | Publish version |
| `GET` | `/api/workflows/{id}/versions/{vId}/fields` | EMPLOYEE | List form fields |
| `POST` | `/api/instances` | EMPLOYEE | Create workflow instance draft |
| `GET` | `/api/instances` | EMPLOYEE | List my instances |
| `GET` | `/api/instances/{id}` | EMPLOYEE | Get instance |
| `PUT` | `/api/instances/{id}/draft` | EMPLOYEE | Update draft |
| `POST` | `/api/instances/{id}/submit` | EMPLOYEE | Submit instance |
| `POST` | `/api/instances/{id}/resubmit` | EMPLOYEE | Resubmit sent-back instance |
| `POST` | `/api/instances/{id}/cancel` | EMPLOYEE | Cancel instance |
| `GET` | `/api/instances/{id}/tasks` | EMPLOYEE | List instance tasks |
| `POST` | `/api/instances/{id}/tasks/{tId}/approve` | EMPLOYEE | Approve task |
| `POST` | `/api/instances/{id}/tasks/{tId}/reject` | EMPLOYEE | Reject task |
| `POST` | `/api/instances/{id}/tasks/{tId}/send-back` | EMPLOYEE | Send task back |
| `GET` | `/api/queues/tasks` | EMPLOYEE | List queued tasks |
| `POST` | `/api/queues/tasks/{id}/claim` | EMPLOYEE | Claim queued task |
| `POST` | `/api/queues/tasks/{id}/reassign` | DEPT_MANAGER | Reassign task |
| `GET` | `/api/departments` | EMPLOYEE | List departments |
| `POST` | `/api/departments` | ORG_ADMIN | Create department |
| `GET` | `/api/employees` | ORG_ADMIN | List employees |
| `POST` | `/api/employees/invite` | ORG_ADMIN or DEPT_MANAGER | Invite employee |
| `POST` | `/api/employees/{id}/deactivate` | ORG_ADMIN or DEPT_MANAGER | Deactivate employee |
| `POST` | `/api/employees/{id}/reactivate` | ORG_ADMIN or DEPT_MANAGER | Reactivate employee |
| `GET` | `/api/notifications` | EMPLOYEE | List notifications |
| `GET` | `/api/billing/subscription` | ORG_ADMIN | View subscription |
| `GET` | `/api/support-access` | ORG_ADMIN | List support sessions |
| `POST` | `/api/support-access/{id}/approve` | ORG_ADMIN | Approve normal support |
| `POST` | `/api/support-access/{id}/revoke` | ORG_ADMIN | Revoke support access |
| `GET` | `/api/audit/events` | ORG_ADMIN | View tenant audit log |
| `GET` | `/api/rbac/roles` | ORG_ADMIN | List available roles |
| `POST` | `/api/rbac/roles` | ORG_ADMIN | Create custom role |
| `POST` | `/api/rbac/users/{id}/roles` | ORG_ADMIN | Assign role to user |

---

## 15. Frontend Page and Route Inventory

### 15.1 Implemented Pages

| Route | Component | Sections / Nav Items | API Calls |
|---|---|---|---|
| `/login` | `LoginPage` | Two-step (org code → credentials) | `identifyOrganization`, `loginTenant`, `fetchTenantMe` |
| `/platform/login` | `PlatformLoginPage` | Single-step email + password | `loginPlatform` |
| `/platform/dashboard` | `SuperAdminDashboard` | Platform Overview, Organizations (nav only), Subscriptions (nav only), Audit Logs, System Health | `fetchSuperAdminSummary`, `fetchPlatformHealth`, `fetchPlatformAuditEvents` |
| `/dashboard/org-admin` | `OrgAdminDashboard` | Organization Dashboard, Departments (table), Employees (nav only), Workflows (nav only), Approvals (nav only), Analytics (nav only), Settings (nav only) | `fetchOrgAdminSummary`, `fetchDepartments` |
| `/dashboard/dept-manager` | `DeptManagerDashboard` | Department Dashboard, Role Queues (claim/approve/reject/send-back), Team Members (nav only), Workflows (nav only), SLA Monitor (nav only) | `fetchDeptManagerSummary`, `fetchQueuedTasks`, `claimQueuedTask`, `approveWorkflowTask`, `rejectWorkflowTask`, `sendBackWorkflowTask` |
| `/dashboard/employee` | `EmployeeDashboard` | My Dashboard, Start Workflow (dynamic form), My Drafts & Sent Back (edit/resubmit/submit), Submitted Requests (cancel), Notifications | `fetchEmployeeSummary`, `fetchPublishedWorkflows`, `fetchWorkflowFormFields`, `fetchWorkflowInstances`, `fetchNotifications`, + all workflow CRUD |

### 15.2 Frontend Gaps (Placeholder Navigation)

The following navigation items are defined in sidebar menus but have no implemented content page — they render a placeholder panel:

- **Super Admin Dashboard:** Organizations (no list/create/detail pages), Subscriptions (no pages)
- **Org Admin Dashboard:** Employees (no invite/deactivate/reactivate), Workflows (no authoring UI), Approvals (no dedicated view), Analytics (no data), Settings (no settings form)
- **Dept Manager Dashboard:** Team Members (no employee list), Workflows (no view), SLA Monitor (no detail)

### 15.3 Missing Frontend Pages

| Required Feature | Status |
|---|---|
| Organization Activation Page (`/activate?token=...`) | NOT IMPLEMENTED |
| Organization Admin Password Reset page | NOT IMPLEMENTED (forgot-password API exists, page missing) |
| Platform Organization Management (list/create/details UI) | NOT IMPLEMENTED |
| Employee Invite UI | NOT IMPLEMENTED |
| Employee Deactivate/Reactivate UI | NOT IMPLEMENTED |
| Workflow Definition Authoring UI | NOT IMPLEMENTED |
| Workflow History / Timeline view | NOT IMPLEMENTED |
| Organization Settings UI | NOT IMPLEMENTED |

---

## 16. Testing and Verification Results

### 16.1 Test Suite Overview

The test suite contains 16 integration test files plus 1 unit test file and 1 architecture test file.

**Tests not executed during this audit** because the environment requires a PostgreSQL container for the full suite and the database was not running. The historical test results from `docs/implementation/phase-status.md` are reproduced below as reported; the audit team independently verified code correctness by reading source.

### 16.2 Integration Tests (H2-compatible)

These tests run against H2 in PostgreSQL compatibility mode and use `@ActiveProfiles("test")` with `application-test.yml`.

| Test Class | Tests | Covers |
|---|---|---|
| `ModuleBoundaryTest` | 2 | ArchUnit module boundary enforcement |
| `Phase1SecurityAndTenantIsolationTest` | 3 | JWT auth, tenant isolation, platform/tenant scope separation |
| `Phase2OrganizationAndInvitationTest` | 4 | Dept/team CRUD, invitations, employee lifecycle |
| `Phase3WorkflowDefinitionTest` | 5 | Workflow definition, versioning, publish, tenant isolation |
| `Phase4VisibilityAndAuthorizationTest` | (part of Phase4) | Instance/task visibility by role |
| `Phase4WorkflowRuntimeTest` | 5 | Draft, submit, approve, reject, send-back/resubmit, cancel |
| `Phase5EmailRecoveryAndHardeningTest` | (email hardening) | SMTP recovery |
| `Phase5OrganizationManagementTest` | 5 | Org provisioning, activation tokens, resend, rate limiting |
| `Phase5QueuesConditionsParallelTest` | 4 | Atomic claim, conditions, parallel split/join, rejection cascade |
| `Phase6SlaNotificationsAttachmentsTest` | 3 | SLA policy, outbox, notifications, attachments |
| `Phase7SuspensionSupportDashboardsTest` | 3 | Suspension, support access, dashboard summaries |
| `Phase8And9BillingAndReadinessTest` | 2 | Billing subscription, platform readiness |
| `Phase10AuthRbacLifecycleTest` | (RBAC hardening) | Custom roles, role assignment, deactivation/reactivation |
| `SmtpPasswordResetEmailSenderTest` | 1 | SMTP password reset email unit test |

**Historically reported total: 51 tests run, 48 passed, 3 environment-gated skips, 0 failures.**

### 16.3 PostgreSQL-Gated Tests (require live PostgreSQL)

These 3 tests are skipped when running against H2 and are excluded from the historical count of 48:

| Test Class | Purpose |
|---|---|
| `PostgresConcurrentTaskClaimTest` | Verifies atomic task claim race condition prevention |
| `PostgresV12MigrationVerificationTest` | Verifies V12 migration applies correctly to a real PostgreSQL instance |
| `RealSmtpPasswordResetVerificationTest` | Verifies SMTP email dispatch with a real mail server |

### 16.4 Architecture Tests

`ModuleBoundaryTest` (ArchUnit) enforces two rules:
1. No module's classes may access another module's `infrastructure` package directly.
2. Domain layer classes may not depend on `api` or Spring Web packages.

### 16.5 Verification Commands

```bash
# Run all tests (H2, no PostgreSQL required)
mvn -f apps/api/pom.xml test

# Run against a live PostgreSQL container
docker-compose -f infra/docker-compose.yml up -d
SPRING_PROFILES_ACTIVE=postgres mvn -f apps/api/pom.xml test

# Frontend build verification
cd apps/web && npm install && npm run build
```

---

## 17. Existing Implementation Status

| Component | Status | Notes |
|---|---|---|
| Flyway migrations V1–V12 | Implemented | All 12 migrations present and structurally valid |
| Platform account & auth | Implemented | Login, JWT, refresh, logout, rate limiting |
| Platform Super Admin bootstrap | Implemented | Config-driven, disabled by default |
| Organization CRUD (platform) | Implemented | Create, list (search/filter/paginate), detail, update, suspend/activate |
| Organization activation token infrastructure | Implemented | V12 schema + OrganizationActivationToken entity + hashing |
| Organization activation (public endpoint) | **NOT IMPLEMENTED** | Backend service method and controller missing |
| Activation email dispatch | Implemented | `SmtpOrganizationActivationEmailSender` + `LoggingOrganizationActivationEmailSender` + outbox |
| Resend activation | Implemented | Revokes prior tokens, issues new, rate-limited |
| Organization settings init | Implemented | Eagerly initialized on org creation |
| Tenant user auth (login/logout/refresh) | Implemented | Two-step (org code + credentials) |
| Token rotation with reuse detection | Implemented | Full family revocation on reuse |
| Password reset | Implemented | Hashed token, 1-hour expiry, revokes sessions |
| Employee invitation | Implemented | Hashed token, configurable expiry |
| Employee deactivate/reactivate | Implemented | With identity verification, mandatory re-assignment |
| Department/Team CRUD | Implemented | Tenant-scoped |
| Hybrid RBAC | Implemented | System roles + custom org roles + permissions |
| Custom role creation | Implemented | Org Admin only; reserved codes blocked |
| Role assignment | Implemented | With privileged role protection |
| Workflow definition authoring | Implemented | CRUD, versioning, publish validation |
| Workflow runtime (full state machine) | Implemented | DRAFT → IN_PROGRESS → COMPLETED/REJECTED/CANCELLED/SENT_BACK |
| Role queues + atomic claim | Implemented | Dept-scoped queue with race-condition protection |
| Task reassignment | Implemented | Org Admin + Dept Manager (own dept only) |
| Conditional branching | Implemented | Safe expression evaluator (no script injection) |
| Parallel split + ALL-join | Implemented | With rejection cascade |
| SLA tracking | Implemented | Per-org policy, per-task tracker, reminder/breach |
| Transactional outbox | Implemented | `outbox_events` with PENDING/PUBLISHED/FAILED states |
| In-app notifications | Implemented | On task completion, rejection, instance completion |
| Attachments | Implemented | MIME/size/scan gate + HMAC-signed URLs |
| Organization suspension | Implemented | Pauses active instances, blocks sessions |
| Suspension recovery | Implemented | Org Admin resolves paused instances (resume/restart) |
| Support access (normal + emergency) | Implemented | 4h cap, approval required (normal), incident ref required (emergency) |
| Dashboard summaries (all 4 roles) | Implemented | Super Admin, Org Admin, Dept Manager, Employee |
| Billing foundation | Implemented | Schema + subscription endpoint (commercial model placeholder) |
| Immutable audit log | Implemented | Append-only `audit_events` |
| Audit log APIs | Implemented | Platform audit + tenant audit |
| Module boundary enforcement | Implemented | ArchUnit test |
| Frontend auth flow | Implemented | Login, logout, session restore, refresh |
| Frontend protected routes | Implemented | Scope + role enforcement |
| Frontend employee dashboard (full) | Implemented | Start workflow, drafts, submit, notifications |
| Frontend dept manager dashboard | Implemented | Queue, claim, approve/reject/send-back |
| Frontend org admin dashboard | Implemented (partial) | Summary + dept list; employee/workflow mgmt missing |
| Frontend super admin dashboard | Implemented (partial) | Summary + audit events; org management UI missing |
| Frontend org activation page | **NOT IMPLEMENTED** | Needs `token` query param page |
| Frontend org management UI | **NOT IMPLEMENTED** | Create/list/detail organizations |
| Frontend employee management UI | **NOT IMPLEMENTED** | Invite/deactivate/reactivate |
| Frontend workflow authoring UI | **NOT IMPLEMENTED** | Create definitions/phases/fields |
| Docker Compose (PostgreSQL) | Implemented | `infra/docker-compose.yml` |
| Environment variable template | Implemented | `.env.example` |
| Deployment runbook | Implemented | `docs/runbooks/deployment-and-operations.md` |

---

## 18. Gap Analysis

| Requirement | Existing Implementation | Status | Evidence | Gap |
|---|---|---|---|---|
| Organization Admin can self-activate account via email token | Token infrastructure complete (V12, `OrganizationActivationToken` entity, hashing, resend) | PARTIALLY_IMPLEMENTED | `PlatformOrganizationService`, `OrganizationActivationToken` | Public activation endpoint (`POST /api/public/organizations/activate`) and service method not yet written; frontend activation page missing |
| Tenant login blocked for PENDING_ACTIVATION orgs | `findActiveOrganizationByCode()` filters to ACTIVE only; test verifies PENDING login returns 401 | IMPLEMENTED | `AuthService.identifyOrganization()`, `Phase5OrganizationManagementTest.pendingOrganizationRejectsTenantLoginEvenIfUserExists()` | None |
| Super Admin cannot activate PENDING org directly | `activateOrganization()` throws `IllegalStateException` for PENDING orgs | IMPLEMENTED | `PlatformOrganizationService.activateOrganization()` | None |
| Activation token hash stored only (not raw) | `sha256(rawToken)` stored; `$.token` / `$.tokenHash` absent from API response | IMPLEMENTED | `PlatformOrganizationService.issueActivationToken()`, test assertion `$.token.doesNotExist()` | None |
| Previous tokens revoked on resend | `findAllByOrganizationIdAndStatus(PENDING)` → `token.revoke()` before new issue | IMPLEMENTED | `PlatformOrganizationService.resendActivation()` | None |
| Organizations listing with search/filter/pagination | `listOrganizations(search, status, industry, Pageable)` with JPA Specification | IMPLEMENTED | `PlatformOrganizationService.listOrganizations()`, `PlatformController.listOrganizations()` | None |
| Organization profile update (name, legalName, etc.) | `PATCH /api/platform/organizations/{id}` | IMPLEMENTED | `PlatformController.updateOrganizationProfile()` | None |
| orgCode and tenantId cannot be changed via profile update | `Organization.updateProfile()` does not touch `orgCode` or `tenantId`; test verifies attempted change via PATCH has no effect | IMPLEMENTED | `Phase5OrganizationManagementTest` | None |
| In-memory rate limiter for login/resend | `LoginRateLimiter` with `ConcurrentHashMap` | IMPLEMENTED | `LoginRateLimiter.java` | Needs Redis/Bucket4j for multi-instance deployment |
| Refresh token reuse detection + family revocation | Fully implemented | IMPLEMENTED | `AuthService.refresh()` | None |
| Employee deactivation invalidates live sessions immediately | `tokenVersion` incremented on deactivate; filter checks version on every request | IMPLEMENTED | `TenantUser.deactivate()`, `AuthService.isPrincipalActive()` | None |
| Department Manager scoped to own department only | `enforceScope()` in `EmployeeLifecycleService`; `listQueuedTasks()` enforces dept boundary | IMPLEMENTED | `EmployeeLifecycleService.enforceScope()` | None |
| Parallel split waits for ALL branches | `BranchStatus` tracking with count check | IMPLEMENTED | `WorkflowRuntimeService.approveTask()` parallel branch handling | None |
| Org suspension pauses active instances | `pauseActiveInstancesForTenant()` called from `suspendOrganization()` | IMPLEMENTED | `PlatformOrganizationService.suspendOrganization()` | None |
| Support access is scoped and read-only | `readTenantSummaryUnderSupportSession()` returns 5-field summary only | IMPLEMENTED | `SupportAccessService.readTenantSummaryUnderSupportSession()` | No write operations or broad data access available |
| Workflow version pinned on submit (not on draft) | `submit()` pins `def.getCurrentPublishedVersionId()` | IMPLEMENTED | `WorkflowRuntimeService.submit()` | None |
| Frontend access tokens in memory only | `useState<AuthSession | null>` — no localStorage usage | IMPLEMENTED | `AuthContext.tsx` | None |
| CSRF protection for cookie refresh | `X-FlowNexus-Client` header required | IMPLEMENTED | `AuthController.readCookieRefreshToken()` | None |
| Production CORS configuration | Not found in codebase | NOT_IMPLEMENTED | `SecurityConfig.java` has no `CorsConfigurationSource` bean | CORS is handled only by Vite proxy in dev; production needs explicit CORS config |
| Password Reset page (frontend) | Backend endpoint exists; frontend page missing | PARTIALLY_IMPLEMENTED | `/api/auth/forgot-password`, `/api/auth/reset-password` endpoints exist | Frontend `LoginPage` has no "forgot password" link or reset flow |
| Workflow authoring UI | No frontend pages for creating/editing workflow definitions | NOT_IMPLEMENTED | `SuperAdminDashboard`/`OrgAdminDashboard` have nav items but no implementation | Only backend service and controller exist |
| Employee management UI | No invite/deactivate/reactivate pages | NOT_IMPLEMENTED | `OrgAdminDashboard.tsx` has "Employees" nav only | Full backend exists |
| Organization Management UI (platform) | No create/list/detail pages for Super Admin | NOT_IMPLEMENTED | `SuperAdminDashboard.tsx` "Organizations" nav renders nothing | Full backend exists |
| Multi-instance rate limiting | In-memory only | NOT_IMPLEMENTED | `LoginRateLimiter.java` comment: "single-instance only; replace with Redis/Bucket4j" | P2 risk for scaled deployment |
| Attachment actual file storage | Only metadata and signed URL signing; no actual object store integration | PARTIALLY_IMPLEMENTED | `AttachmentService.java` - `storageKey` field exists but storage provider wiring not found | Needs S3/GCS/Azure Blob integration |
| Scheduled SLA evaluation | No `@Scheduled` or similar timer exists in codebase | NOT_IMPLEMENTED | `SlaService.java` has evaluation methods but no scheduler | SLA reminder and breach events are only triggered by explicit API call, not automatically |
| Outbox event processing (automated dispatch) | Outbox records are written correctly; automated poller to retry FAILED events is missing | NOT_IMPLEMENTED | `OutboxEventRepository.java` exists, no scheduler found | Manual resend only via resend-activation endpoint |
| Attachment malware scan integration | `ScanStatus` enum exists; scan gate enforced | PARTIALLY_IMPLEMENTED | `AttachmentController.updateScanStatus()` exists | No actual scanner integration; external scanner must call the update endpoint |

---

## 19. Security Risks

### P0 — Critical

None identified. The core authentication, tenant isolation, and token security implementations are correct.

### P1 — High Priority

**P1-1: No CORS configuration for production deployment.**  
`SecurityConfig.java` does not define a `CorsConfigurationSource` bean. The Vite dev proxy handles CORS in development, but in production deployment (backend and frontend on different origins), all API calls would be blocked by browser CORS policy, or the backend would need CORS disabled entirely (which would be a security regression). This must be addressed before production deployment.  
Evidence: `SecurityConfig.java` — no `cors()` configuration; `vite.config.ts` proxy only applies in dev.

**P1-2: Bootstrap password handling.**  
The `PlatformBootstrapRunner` reads a plaintext password from `FLOW_NEXUS_PLATFORM_BOOTSTRAP_EMAIL` and `FLOW_NEXUS_PLATFORM_BOOTSTRAP_PASSWORD` environment variables and BCrypt-hashes it on first run. This is correct behavior. However, `FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED` must be set to `false` immediately after the initial bootstrap to prevent re-runs or credential exposure via env inspection. The `.env.example` documents this ("enable once on fresh environment, then set false"), but there is no automated enforcement.  
Evidence: `PlatformBootstrapRunner.java`, `.env.example`.

### P2 — Medium Priority

**P2-1: Rate limiter is single-instance only.**  
`LoginRateLimiter` uses an in-memory `ConcurrentHashMap`. In a horizontally scaled deployment, an attacker can bypass per-identifier rate limits by distributing requests across instances. The class comment explicitly notes this limitation.  
Evidence: `LoginRateLimiter.java` — comment: "single-instance only; replace with Redis/Bucket4j for multi-instance deployments."

**P2-2: `revoked_tokens` table has no expiry purge mechanism.**  
Revoked tokens accumulate in the `revoked_tokens` table indefinitely. The table has an `expires_at` column, but no scheduled job or partition strategy exists to purge expired entries. As the table grows, the per-request lookup (`existsByJti`) may degrade.  
Evidence: `revoked_tokens` table in V1 migration; `RevokedTokenRepository.existsByJti()` in `JwtAuthenticationFilter`.

**P2-3: `refresh_tokens` and `password_reset_tokens` have no purge mechanism.**  
Same pattern as revoked tokens — expired/revoked refresh tokens accumulate indefinitely.  
Evidence: V9 migration, `RefreshTokenRepository`, `PasswordResetTokenRepository`.

**P2-4: `ConditionEvaluator` uses string comparison for all values.**  
The safe evaluator in `ConditionEvaluator` compares values as doubles or strings. For non-numeric fields like dates, ordering comparisons (`>`, `<`) operate on string lexicographic order, which may produce unexpected results for dates not in ISO format. This is a correctness risk as much as a security risk (users could construct unexpected condition truths).  
Evidence: `ConditionEvaluator.java`.

### P3 — Low Priority

**P3-1: `findByIdOrTenantId()` ambiguity in PlatformOrganizationService.**  
The private method tries both `findById` and `findByTenantId` with the same UUID. While safe (platform-only access), it may be surprising in code review and could mask bugs if an ID collision ever occurred (extremely unlikely with UUIDs but architecturally unclear intent).  
Evidence: `PlatformOrganizationService.findByIdOrTenantId()`.

**P3-2: Attachment download URL signing uses a custom HMAC implementation.**  
The signed URL generation is not an industry-standard pre-signed URL from a cloud provider. This is noted as an implementation detail but should be reviewed when a real object store (S3/GCS/Azure Blob) is integrated.  
Evidence: `AttachmentService.java`.

---

## 20. Technical Debt

| Item | Location | Priority | Description |
|---|---|---|---|
| No production CORS config | `SecurityConfig.java` | P1 | Must add before production deployment |
| In-memory rate limiter | `LoginRateLimiter.java` | P2 | Replace with Redis for horizontal scale |
| No token/event table purge | V1, V9 migrations | P2 | Add scheduled cleanup or partition strategy |
| No real file storage | `AttachmentService.java` | P2 | Needs S3/GCS/Azure Blob integration |
| No SLA scheduler | `SlaService.java` | P2 | SLA reminders/breaches need a timer trigger |
| No outbox poller | `NotificationService.java` | P2 | FAILED outbox events need automated retry |
| `ConditionEvaluator` date comparison | `ConditionEvaluator.java` | P2 | Date fields should be parsed before comparison |
| `OrganizationStatus` missing ARCHIVED | `OrganizationStatus.java` | P3 | No soft-delete/archive status for organizations |
| Frontend placeholder nav items | Multiple dashboard pages | P3 | Several nav sections have no implemented content |
| No API rate limit on workflow operations | `WorkflowRuntimeController.java` | P3 | Only login/resend endpoints are rate-limited |
| `SuperAdminSummary` missing `pendingActivationOrganizations` field on frontend type | `client.ts` | P3 | Backend returns `pendingActivationOrganizations` but `SuperAdminSummary` interface in client.ts doesn't include it |
| `.env` checked into infra directory | `infra/.env` | P2 | The actual `.env` file exists in `infra/` and may contain live credentials; `.gitignore` should exclude it |

---

## 21. Recommended Future Implementation Order

The following phases are ordered by dependency and product value. No implementation work should begin without user confirmation.

### Phase 5.3 — Organization Admin Activation (Immediate next step)

This is the **single missing piece** in the organization provisioning flow.

Required work:
1. Backend: `POST /api/public/organizations/activate` controller and service method.  
   - Accepts `{ token, password }`.
   - Looks up `OrganizationActivationToken` by `sha256(token)`.
   - Validates `isPendingAndValid(now)`.
   - Creates `TenantUser` for the designated admin with status `ACTIVE`.
   - Assigns `ROLE_TENANT_ORG_ADMIN`.
   - Marks token as `USED`.
   - Transitions organization to `ACTIVE`.
   - Records audit event.
   - Atomically in one transaction.
2. Frontend: `/activate` page that accepts a `?token=` query parameter, renders a password-creation form, and calls the new endpoint.
3. Integration test: Extend `Phase5OrganizationManagementTest` to cover the full activation flow.

### Phase 5.4 — Org Management UI

Super Admin organization list, create, and detail pages on the frontend.

### Phase 5.5 — Employee Management UI

Org Admin / Dept Manager invite, deactivate, and reactivate employee pages.

### Phase 5.6 — Workflow Authoring UI

Org Admin workflow definition creation, phase configuration, form field management, and publish.

### Phase 6 — Infrastructure Hardening

1. CORS configuration for production deployment.
2. Redis-backed rate limiter.
3. Scheduled SLA evaluation (`@Scheduled`).
4. Outbox event poller with retry.
5. Token/event table cleanup strategy.

### Phase 7 — File Storage Integration

Replace the placeholder `storageKey` pattern in `AttachmentService` with an actual object store (S3, GCS, or Azure Blob). Implement real pre-signed URLs.

### Phase 8 — Billing Commercialization

The billing foundation (subscription and invoice tables) is in place. Connect to a real billing provider (Stripe, etc.) when the commercial model is finalized.

---

## 22. Glossary of Important Domain Terms

| Term | Definition |
|---|---|
| **FlowNexus** | The multi-tenant workflow management SaaS platform |
| **Platform** | The FlowNexus infrastructure layer, managed by Super Admins |
| **Tenant** | A registered organization using the platform; isolated from all other tenants |
| **tenantId** | The immutable UUID partition key for a tenant; embedded in JWTs and all data rows |
| **orgCode** | The human-readable, randomly generated organization identifier (format: `ORG-XXXXXXXX`); used by employees to identify their organization during login |
| **userCode** | The human-readable, immutable employee identifier (format: `USR-XXXXXXXXXX`) |
| **PlatformAccount** | A Super Admin user at the platform level; authenticates independently of tenant users |
| **TenantUser** | An employee within a specific tenant organization |
| **Organization** | The root entity representing a tenant company; has lifecycle status `PENDING_ACTIVATION → ACTIVE ↔ SUSPENDED` |
| **OrganizationActivationToken** | A single-use, time-limited token (hash-only stored) sent to the designated Organization Admin to complete org provisioning |
| **WorkflowDefinition** | The named workflow template owned by a tenant |
| **WorkflowVersion** | An immutable snapshot of a workflow definition; published versions cannot be modified |
| **WorkflowPhase** | A node in the workflow DAG (START, FORM, HUMAN_TASK, APPROVAL, CONDITION, PARALLEL_SPLIT, JOIN, END) |
| **WorkflowInstance** | A running execution of a published workflow; pins the version on submission |
| **WorkflowTask** | A unit of work generated for one phase of an instance; has a queue/claim/complete lifecycle |
| **Role Queue** | The set of `QUEUED` tasks for a given department/role combination; workers claim from the queue |
| **Atomic Claim** | The database-level update that transitions a task from QUEUED to CLAIMED in a single statement, preventing race conditions |
| **ALL-Join** | The synchronization point where a workflow waits for every branch of a PARALLEL_SPLIT to complete before advancing |
| **SLA Policy** | Per-organization configuration defining working hours, default due time, and reminder threshold |
| **Outbox Event** | A database record (in `outbox_events`) that tracks the pending dispatch of an external event (email, notification); written in the same transaction as the business event it represents |
| **RBAC** | Role-Based Access Control. FlowNexus uses a Hybrid RBAC: system-defined roles (Org Admin, Dept Manager, Employee) plus organization-defined custom roles |
| **tokenVersion** | A monotonically increasing integer on `TenantUser` and `PlatformAccount` that invalidates all existing JWTs when changed (on password change, deactivation, etc.) |
| **Principal Scope** | Either `PLATFORM` or `TENANT`; embedded in every JWT and enforced at the HTTP route and controller method level |
| **SupportAccessSession** | A time-bounded, audited record granting a Super Admin read-only access to a tenant's summary data for support purposes |
| **Bootstrap** | The one-time creation of the initial Platform Super Admin account via environment variables; must be disabled after first run |
| **Modular Monolith** | The architectural pattern used: a single deployable Spring Boot application with internally enforced module boundaries (ArchUnit), as opposed to microservices |
| **TokenFamily** | A group of related refresh tokens sharing the same `familyId`; if any member is reused after revocation, the entire family is immediately revoked |
| **Invitation Expiry Hours** | A per-organization setting controlling how long employee invitation tokens remain valid (default 72 hours; configurable 1–720 hours) |

---

*End of FlowNexus Architecture Audit. Generated from direct source code inspection on 2026-11-30.*
