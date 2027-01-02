# 17 — Testing & Verification Strategy

## 1. Existing Verified Stack
- **JUnit 5 + Mockito + Spring Boot Test + MockMvc** (`@ActiveProfiles("test")` on H2 2.2)
- **PostgreSQL 16.14 Integration & Concurrency Suites** (`@ActiveProfiles("postgres")`, Flyway `V1`–`V27`)
- **ArchUnit 1.3.0** (`ModuleBoundaryTest`, 9 structural rules)
- **Frontend Build Verification** (`tsc && vite build`)

## 2. Mandatory Gates for Every Evolution Phase (`E-1`–`E-6`)
1. **Unit Tests:** Pure domain invariants, expression/filter validation, formula-injection/path-traversal guards.
2. **ArchUnit Gate:** Zero cross-module `infrastructure` access, `SharedKernel` purity, acyclic module graph.
3. **H2 Integration & Security Gate:** Cross-tenant isolation (`404`), RBAC/scope enforcement (`403`), audit event persistence.
4. **PostgreSQL 16.14 Concurrency Gate:** `PESSIMISTIC_WRITE` / `FOR UPDATE SKIP LOCKED` contention tests and Flyway forward-only migration validation (`ddl-auto: validate`).
5. **Frontend Gate:** `npm run build` (`tsc && vite build`) + zero mock data.
