# Flow Nexus — Repository Baseline (Phase 0)

**Inspection Date:** 2026-11-28  
**Workspace Path:** `e:\Nexora v.1`

---

## 1. Actual Repository & Stack Findings

- **Repository State:** **Empty / Greenfield.** At the start of Phase 0, `e:\Nexora v.1` contained `0` files, `0` directories, and no `.git` repository (`git status` returned `fatal: not a git repository`).
- **Reported Stack vs. Verified State:**
  - The HLD/LLD v0.1 (§3) and Kiro Implementation Plan v0.1 (p. 1) mention a prior read-only audit of an existing **Java 21 / Spring Boot 3.3.2 / PostgreSQL / Flyway / Redis / Kafka / React 18 + TypeScript + Vite (TanStack Query, Zustand, Axios, XYFlow)** codebase.
  - **Verification result:** None of those source files, build scripts (`pom.xml`, `build.gradle`, `package.json`), Flyway migrations, frontend routes, tests, or `infra/` configs exist in `e:\Nexora v.1`.
  - **Only Phase 0 documentation** has been created in `docs/implementation/` during this phase. No application code, schema, or infrastructure was created or modified.

## 2. Local Workstation Toolchain Observed on PATH

Checked via `Get-Command git,java,mvn,gradle,node,npm,pnpm,docker`:
- **Available on PATH:** `git.exe`, `java.exe`, `node.exe`, `npm.ps1`, `docker.exe`
- **Not on PATH:** `mvn`, `gradle`, `pnpm` (if Java/Spring Boot is scaffolded here, use Maven Wrapper `mvnw.cmd` or Gradle Wrapper `gradlew.bat`).

## 3. Existing Repository & Module Map

```text
e:\Nexora v.1\
└── docs\
    └── implementation\
        ├── source-documents.md
        ├── requirements-understanding.md
        ├── requirements-traceability.md
        ├── repository-baseline.md
        ├── phased-plan.md
        └── phase-status.md
```

No `apps/api`, `apps/web`, `contracts/`, `infra/`, or `db/migration/` directories exist yet.

## 4. Existing Build, Test, Lint, and Migration Commands

- **Build:** None configured (no `pom.xml`, `build.gradle`, or `package.json` present).
- **Test:** None configured (no unit, integration, or architecture tests present).
- **Lint / Format:** None configured.
- **Database Migrations:** None configured (no Flyway/Liquibase migrations present).

## 5. Classification: Reuse / Harden / Refactor / Missing / Unresolved

- **Reuse:** None (0 existing code modules).
- **Harden:** None (no existing auth, tenant context, or runtime code to harden).
- **Refactor:** None.
- **Missing (100% of product scope):** All backend modules (`platform`, `identity`, `organization`, `workflowdefinition`, `workflowruntime`, `assignment`, `approval`, `sla`, `attachments`, `notifications`, `billing`, `audit`, `sharedkernel`), all Flyway migrations, all frontend features (`super-admin`, `organization-admin`, `department-manager`, `employee`, `workflows`), OpenAPI contracts, local Docker Compose infrastructure, and test suites.
- **Unresolved / Needs Decision Before Phase 1:**
  1. Confirm whether an existing Flow Nexus codebase should be cloned/copied into `e:\Nexora v.1`, **or** if we are scaffolding a greenfield repository from scratch following HLD §13.1 (`apps/api` + `apps/web`).
  2. If greenfield, confirm build tool preference for `apps/api` (**Gradle** vs **Maven** with wrapper, per HLD §13.6) and package manager for `apps/web` (`npm` is installed on PATH).

## 6. High-Risk Gap Summary

Because the repository is empty, all high-risk areas from the HLD/LLD are **complete gaps** that must be built with strict guardrails from Phase 1 onward:
- **Tenant IDOR / Isolation:** No authentication filter, `TenantContext`, or tenant-scoped repository base exists yet.
- **Platform Super Admin Separation:** No `PLATFORM` vs `TENANT` principal/authority separation or env-based bootstrap exists yet.
- **Role Scope & Membership:** No Organization/Department/Team/Employee schema or single-membership enforcement exists yet.
- **Workflow Versioning & Runtime:** No immutable `workflow_version`, run snapshot pinning, or `workflow_instance` state machine exists yet.
- **Role Queues / Claim & Send-Back:** No `QUEUED -> CLAIMED` atomic compare-and-set or Send-Back edit-lock enforcement exists yet.
- **Conditional Branches & Parallel Joins:** No safe expression evaluator, branch lineage IDs, or idempotent `ALL` join logic exists yet.
- **Organization Suspension & Support Access:** No session/token revocation on suspension, per-run Admin review on reactivation, or audited support-session flow exists yet.
- **Attachment Authorization:** No private object storage integration, malware scan hook, or participating-department/node authorization check exists yet.

## 7. Adjustments Required for Phase 1+

- Because there is no existing codebase to "harden", **Phase 1 must be preceded by (or begin with) minimal project scaffolding** for the agreed stack (e.g., initializing Git, `apps/api` Spring Boot 3.3.x + Java 21 + PostgreSQL/Flyway + Test/ArchUnit harness, `apps/web` React 18 + TypeScript + Vite if needed for auth/shell, and `infra/local/docker-compose.yml` for Postgres/Redis/Kafka/object storage) — **only after** the user confirms whether this is greenfield or an existing repo will be imported.
