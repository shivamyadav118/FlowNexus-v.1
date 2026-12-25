# LLD-03 — Test Strategy

- **Status:** `PROPOSED FOR PRODUCT OWNER REVIEW`

---

## 1. Test Pyramid & Coverage Requirements

| Layer | Target / Framework | Required Scenarios |
|---|---|---|
| **ArchUnit (`ModuleBoundaryTest`)** | JUnit 5 + ArchUnit | Verify `modules/identity` has zero imports of `modules/organization`; `modules/organization` does not access `modules/identity.infrastructure..`; `sharedkernel` has no JPA/module dependencies. |
| **Unit Tests** | JUnit 5 | Code normalization/regex (`^[A-Z0-9][A-Z0-9_-]{1,63}$`), `MembershipHistory.computeEffectiveNow` monotonicity, `ACTIVE → ARCHIVED` terminal state transitions, `ResourceTargetDescriptor` exact-ID matching. |
| **H2 + MockMvc Integration Tests** | `@SpringBootTest`, `MockMvc` | Full CRUD for `BusinessUnit`, `Branch`, `Location`, `DepartmentLocation`, `Team.locationId`; mixed root + BU departments; transfer endpoint (`409` on deactivated employee, `409` on archived destination, automatic revocation of non-ORG scopes, preservation of `ORGANIZATION` scopes); archive blocking (`409` on active employees/children/pending invitations) while permitting archive when referenced by historical workflow instances (**OS-DEC-07**); Core Config invalidation on structural mutations. |
| **Negative Security & Cross-Tenant Tests** | `MockMvc` | Cross-tenant `GET`/`PATCH`/`archive`/`transfer` returns non-disclosing `404`; `TENANT_EMPLOYEE` / `TENANT_DEPT_MANAGER` blocked (`403`) from `ORG_ADMIN` endpoints; `BUSINESS_UNIT` / `BRANCH` / `LOCATION` scope **does not** inherit downward to child `Department`/`Team` (**OS-DEC-08**); transfer **never** auto-grants destination permissions (**OS-DEC-06**). |
| **PostgreSQL 16 Migration & Constraint Tests** | `@EnabledIfEnvironmentVariable` (`FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY=true`) | Fresh `V1–V20`, upgrade `V18 → V20`, `ddl-auto=validate`, `uq_*_tenant_name_ci` case-insensitive uniqueness, `chk_*_code_format`, `uq_membership_history_current`, `ex_mh_no_overlap` (`23P01`), composite `(tenant_id, id)` FKs on `tenant_user_role_scopes`. |
| **PostgreSQL 16 Concurrency Tests** | 2-thread `ExecutorService` + `CountDownLatch` | (1) Concurrent `transfer` vs `archiveDepartment` (asserts 1 success, 1 `409`, consistent final DB state); (2) Concurrent `transfer` vs `transfer` on same employee (asserts monotonic non-overlapping `membership_history`, 1 open row); (3) Concurrent `invite` vs `archiveLocation`/`archiveDepartment`. |
| **Frontend Build & Real Chrome E2E** | `tsc && vite build` + Chrome CDP | Verify Business Unit / Branch / Location CRUD, mixed Org+BU departments, Department–Location assignment, Employee Transfer with scope-revocation banner, Membership History view, mobile `390px` zero overflow, zero console errors. |
