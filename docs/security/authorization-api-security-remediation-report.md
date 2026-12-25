# FlowNexus — Authorization & Persistent API Security Remediation Report (Post-Verification Closure)

- **Branch / Commit:** `main` @ `3a76242` (plus working-tree remediation changes)
- **Target Stack:** Java 21 target (running on JDK `23.0.1`), Spring Boot `3.3.5`, Spring Security, Spring Data JPA, Flyway, JJWT `0.12.6`, PostgreSQL `16.14`, H2 `2.2.224` (test profile), React 18 / TypeScript / Vite
- **Scope:** Post-remediation independent security verification, closure of remaining `primaryDepartmentId` authorization usages, live PostgreSQL 16 migration verification, and regression testing.

---

## 1. Executive Summary & Independent Verification Findings

An independent post-remediation audit of the codebase identified and closed **four remaining gaps** beyond the initial remediation pass:
1. **`WorkflowRuntimeService`** (lines 175, 233, 502, 550, 832, 856) still queried `TenantUser::getPrimaryDepartmentId` for queue, reassignment, instance visibility, and task action authorization. Replaced all six with `identityUserService.findAuthorizedDepartmentIds(tenantId, actorId)` (backed by `ACTIVE` `TenantUserRoleScope` rows).
2. **`DashboardService.getDeptManagerSummary`** (line 92) fell back to `runtimeService.listQueuedTasks(tenantId, null, null)` when `primaryDepartmentId` was `null`, leaking all tenant queued tasks. Replaced with `findAuthorizedDepartmentIds` and explicit `AccessDeniedException` (`403`) when no active `DEPARTMENT` scope exists.
3. **`AttachmentService.requireAuthorizedCleanAttachment`** (line 134) used `actor.getPrimaryDepartmentId()`. Replaced with `findAuthorizedDepartmentIds`.
4. **`PlatformOrganizationService.validateActivationPassword`** (line 554) checked `128` characters without enforcing the 72-byte UTF-8 BCrypt limit. Added explicit `<= 72` UTF-8 byte validation.

All remaining `FIXED` items were verified against source code and passing tests. Live **PostgreSQL 16.14** verification of `V14` and `V15` passed in full (`PostgresV14AndV15SecurityMigrationTest`).

---

## 2. Independent Verification Matrix (`SEC-REM-01` – `SEC-REM-12` + Closure Checks)

| Issue ID | Finding | Code Correction & Exact Location | Regression Test | Status |
|---|---|---|---|---|
| `SEC-REM-01` | Global permission union; `primaryDepartmentId` fallback | `AuthorizationScopeEvaluator.java` (3-way tenant check, same-assignment perm+scope, `OR` within assignment, no `primaryDepartmentId` fallback); `WorkflowRuntimeService`, `DashboardService`, `AttachmentService` updated to `findAuthorizedDepartmentIds` | `SecurityAndAuthorizationRemediationTest` (`sameAssignmentCorrelation...`, `deptManagerDashboardDeniesWithoutActiveDepartmentScope...`) | **FIXED** |
| `SEC-REM-02` | `WorkflowDefinition` & `renameDepartment` missing scope checks | `WorkflowDefinitionService.java` (preserving creator draft authoring), `OrganizationStructureService.java` (`renameDepartment`) | `SecurityAndAuthorizationRemediationTest.workflowDefinitionAndDepartmentRenameEnforceScopeBoundaries` | **FIXED** |
| `SEC-REM-03` | Unscoped employee/invitation list queries (`findAll().stream()`) | `TenantUserRepository.findByTenantId` & `findByTenantIdAndPrimaryDepartmentIdIn`, `EmployeeLifecycleService.listForActor`, `InvitationService.listByDepartment` | `SecurityAndAuthorizationRemediationTest` + `Phase10AuthRbacLifecycleTest` | **FIXED** |
| `SEC-REM-04` | Role mutations did not bump `tokenVersion`; missing delegation guard | `RbacService.assignRoleToUser` & `IdentityUserService.replaceUserRoles` bump `tokenVersion` + revoke refresh tokens + block non-admin self-escalation | `SecurityAndAuthorizationRemediationTest.roleAssignmentBumpsTokenVersionAndBlocksOldJwtImmediately` | **FIXED** |
| `SEC-REM-05` | Refresh JSON leak, shared refresh endpoint, missing row lock | `@JsonIgnore` on `LoginResult.refreshToken()`, `RefreshTokenRepository.findByTokenHashForUpdate`, `/api/platform/auth/refresh` (`fn_platform_refresh`), scope checks, `TOKEN_REUSE_DETECTED` audit, `/logout-all` | `Phase10AuthRbacLifecycleTest.refreshTokenRotationAndReuseDetectionRevokesFamily`, `SecurityAndAuthorizationRemediationTest.refreshCookieBoundary...` | **FIXED** |
| `SEC-REM-06` | JWT missing `iss`, `aud`, `kid` rotation, clock skew, `tenantId`/`orgId` check | `JwtTokenService.java` (`iss=flownexus-api`, `aud=flownexus-tenant|platform`, `kid` key locator, `clockSkewSeconds(30)`, tenant/org validation) | `SecurityAndAuthorizationRemediationTest.jwtRejectsWrongAudienceOrUnknownKid` | **FIXED** |
| `SEC-REM-07` | Blind `X-Forwarded-For` trust; missing CORS & Origin checks | `AuthController` & `EmailVerificationController` use `req.getRemoteAddr()`; `SecurityConfig` `CorsConfigurationSource`; `Origin`/`Referer` check | `SecurityAndAuthorizationRemediationTest.refreshCookieBoundaryAndOriginCsrfAndSuspensionWork` | **FIXED** |
| `SEC-REM-08` | BCrypt 72-byte silent truncation | `<= 72` UTF-8 byte check in `AuthService.confirmPasswordReset`, `InvitationService.acceptInvitation`, `PlatformOrganizationService.validateActivationPassword` | `SecurityAndAuthorizationRemediationTest.passwordOver72Utf8BytesRejectedAndReactivationChallengeEnforced` | **FIXED** |
| `SEC-REM-09` | `InvitationService` skipped `teamId` dept check, active org, `setPrimaryMembership` | `InvitationService.java` (authz before `teamId` validation, `OrganizationStatusPort`, `setPrimaryMembership`) | `Phase2OrganizationAndInvitationTest`, `Phase10AuthRbacLifecycleTest` | **FIXED** |
| `SEC-REM-10` | Unverified reactivation `verifiedIdentity` string | `ReactivationChallenge` (`V14`), `IdentityUserService.issueReactivationChallenge` / `verifyAndConsumeReactivationChallenge` (SHA-256, `MAX_ATTEMPTS=5`, 24h TTL, `FOR UPDATE`), required for non-admins | `SecurityAndAuthorizationRemediationTest.passwordOver72Utf8BytesRejectedAndReactivationChallengeEnforced` | **FIXED** |
| `SEC-REM-11` | `suspendOrganization` did not revoke tenant refresh tokens | `PlatformOrganizationService.suspendOrganization` -> `revokeAllRefreshTokensForTenant` | `SecurityAndAuthorizationRemediationTest.refreshCookieBoundaryAndOriginCsrfAndSuspensionWork` | **FIXED** |
| `SEC-REM-12` | Composite tenant FKs, `NULLS NOT DISTINCT`, fail-closed legacy backfill | `V14__authorization_security_remediation.sql` + `V15__authorization_scopes_pg_constraints.sql` | `PostgresV14AndV15SecurityMigrationTest` (live PostgreSQL 16.14) | **FIXED** |
| `SEC-REM-13` | Support-access state machine, normal/emergency, expiry, dual audit | `SupportAccessService.java` (`PENDING_ORG_APPROVAL -> ACTIVE -> REVOKED|EXPIRED`, dual audit, `markAuditReviewed`) | `Phase7SuspensionSupportDashboardsTest` | **FIXED** |
| `SEC-REM-14` | Core Organization Configuration invitation gate (`CORE == APPROVED`) | `organizationdiscovery` module (`M2`/`M5`) not yet implemented in codebase | N/A | **OPEN / DEFERRED TO M2–M5** |

---

## 3. Exact Test, Build & PostgreSQL 16 Verification Results

- **Backend Offline Suite (`mvn.cmd -B -o -f "apps\api\pom.xml" test`):**
  - **Tests run:** `73` | **Passed:** `68` | **Failed:** `0` | **Errors:** `0` | **Skipped (environment-gated):** `5` (`BrevoLiveSmtpDeliveryTest`, `PostgresConcurrentTaskClaimTest`, `PostgresV12MigrationVerificationTest`, `PostgresV14AndV15SecurityMigrationTest`, `RealSmtpPasswordResetVerificationTest`).
  - **ArchUnit (`ModuleBoundaryTest`):** `3/3` passed (including `sharedkernelMustNotDependOnModulesOrJpaRepositories`).
- **Live PostgreSQL 16.14 Migration Suite (`FLOW_NEXUS_RUN_PG_MIGRATION_VERIFY=true mvn.cmd -B -o -f "apps\api\pom.xml" test -Dtest=PostgresV14AndV15SecurityMigrationTest`):**
  - **Tests run:** `1` | **Passed:** `1` | **Failed:** `0` | **Errors:** `0` | **Skipped:** `0`.
  - Verified on `PostgreSQL 16.14`: fresh `V1`–`V15` migration + Hibernate `ddl-auto=validate`, cross-tenant `department_id` composite FK rejection, `uq_turs_active_scope` (`NULLS NOT DISTINCT`) duplicate rejection, distinct multi-`TEAM` scope coexistence, and `V13 -> V15` upgrade backfill (`ORG_ADMIN -> ORGANIZATION ACTIVE`, ambiguous `NULL`-dept non-admin -> `PENDING_SCOPE_REVIEW` with `scope_type = NULL`).
- **Frontend Build (`npm.cmd --prefix "apps\web" run build`):**
  - `tsc && vite build` **passed** (`52 modules transformed`, `2.44s`).

---

## 4. Product Owner Decisions Required & Residual Risks

1. **Product Owner Decisions Required:**
   - **Login Identity Contract:** Existing code uses `tenantId + email + password` (`AuthController.java:55-66`), whereas earlier product requirements specified `Organization Code -> User ID + Password`. Requires explicit Product Owner confirmation before changing the login contract.
   - **Email Verification Enforcement (`SEC-01`):** Whether `AuthService.loginTenant` must block login when `emailVerified == false`.
   - **Core Configuration Invitation Gate (`SEC-REM-14`):** Confirm `M2`/`M5` sequencing for blocking new org invitations until Core Discovery configuration is `APPROVED`.
2. **Residual Operational Risks:**
   - `LoginRateLimiter` remains in-memory single-instance; multi-instance production deployment requires Redis externalization.
   - Concurrent `/api/auth/refresh` and `reactivation_challenges` locking is verified by schema/code (`@Lock(PESSIMISTIC_WRITE)`), while multi-thread contention tests were not added to the H2 suite.
