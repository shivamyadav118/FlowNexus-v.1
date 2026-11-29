-- PostgreSQL 15+ only: Enforce system role uniqueness across NULL tenant_id via NULLS NOT DISTINCT
ALTER TABLE roles DROP CONSTRAINT uq_roles_scope_tenant_code;

CREATE UNIQUE INDEX uq_roles_scope_tenant_code
    ON roles (scope, tenant_id, code)
    NULLS NOT DISTINCT;
