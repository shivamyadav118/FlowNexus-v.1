# 08 — Security & Multi-Tenancy Analysis

## Implemented Controls
1. **Strict Scope Separation:** `RoleConstants.SCOPE_PLATFORM` vs `RoleConstants.SCOPE_TENANT` enforced in `SecurityConfig` and `@PreAuthorize`.
2. **Server-Derived Tenant Context:** `TenantContext` populated by `JwtAuthenticationFilter` from signed JWT claims; never trusted from client request bodies.
3. **Database Tenant Isolation:** All tenant repositories filter by `tenantId` (`findByIdAndTenantId`); cross-tenant lookups return `404` non-disclosing responses.
4. **Live Authorization in Async Workers:** `ReportExportWorker` re-validates `IdentityUserService.findActiveRoleCodesForUser` at execution time.
5. **CORS & HTTP Security Headers:** `SecurityConfig` enforces explicit origin allowlist, `Idempotency-Key` header support, `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, and `Referrer-Policy`.
6. **Artifact & Export Safety:** `ReportArtifactStorage` blocks `..` and absolute path traversal; `ReportExportRenderer` prevents CSV formula injection (`CWE-1236`).

## Remaining Security Considerations
- Platform bootstrap (`FLOW_NEXUS_PLATFORM_BOOTSTRAP_ENABLED`) must be set to `false` in Render after initial Super Admin login.
- Rate limiting is enforced on login/activation (`LoginRateLimiter`); general API gateway rate limiting can be added at edge/WAF if needed.
