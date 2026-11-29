-- Phase 3 (RBAC Constraint Hardening):
-- 1. Enforce PLATFORM role isolation: PLATFORM-scoped roles must have tenant_id IS NULL
-- 2. Enforce tenant/organization integrity on roles

ALTER TABLE roles
    ADD CONSTRAINT chk_platform_role_no_tenant
    CHECK (scope <> 'PLATFORM' OR tenant_id IS NULL);

ALTER TABLE roles
    ADD CONSTRAINT chk_role_org_tenant_match
    CHECK (organization_id IS NULL OR tenant_id IS NOT NULL);
