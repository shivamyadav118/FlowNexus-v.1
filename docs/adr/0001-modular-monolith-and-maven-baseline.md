# ADR-0001: Modular Monolith & Maven Baseline

- **Date:** 2026-11-29
- **Status:** Accepted (Phase 1)

## Context
The workspace `e:\Nexora v.1` started empty (Phase 0 discovery). The HLD/LLD v0.1 specifies a Java 21 / Spring Boot 3.3.x modular monolith with PostgreSQL/Flyway, strict module ownership, and architecture-boundary checks. On the local workstation, JDK 23 and IntelliJ-bundled Maven 3 are available, while `mvn` and `gradle` are not on `PATH`.

## Decision
1. Scaffold `apps/api` as a **Spring Boot 3.3.5** modular monolith targeting **Java 21** using **Maven** (`apps/api/pom.xml`).
2. Organize backend capabilities under `com.flownexus.modules.<capability>` (`platform`, `identity`, `audit`, etc.) with `api/`, `application/`, `domain/`, and `infrastructure/` layers and a minimal `com.flownexus.sharedkernel` package.
3. Enforce module boundaries via **ArchUnit** (`ModuleBoundaryTest`) so no module accesses another module's `infrastructure` package and `domain` packages stay free of web/API dependencies.
4. Use **Flyway** (`classpath:db/migration`) with additive, reversible SQL migrations and `spring.jpa.hibernate.ddl-auto=validate`.

## Consequences
- All Phase 1–9 backend modules live in one deployable Spring Boot unit with strict package boundaries and independent database table ownership.
- Local tests run fast against H2 in PostgreSQL compatibility mode (`application-test.yml`), while production/dev targets PostgreSQL.
