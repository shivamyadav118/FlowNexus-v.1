-- Phase 2 (Auth/RBAC/Lifecycle Hardening):
-- Additive migration for immutable org_code & user_code, Hybrid RBAC,
-- refresh_tokens, password_reset_tokens, and task_reassignment_history.

-- 1. Organization immutable human-readable identifier (org_code)
ALTER TABLE organizations ADD COLUMN org_code VARCHAR(32);

UPDATE organizations
SET org_code = CONCAT('ORG-', UPPER(SUBSTR(REPLACE(CAST(id AS VARCHAR(36)), '-', ''), 1, 8)))
WHERE org_code IS NULL;

ALTER TABLE organizations ALTER COLUMN org_code SET NOT NULL;
ALTER TABLE organizations ADD CONSTRAINT uq_organizations_org_code UNIQUE (org_code);
CREATE INDEX idx_organizations_org_code ON organizations (org_code);

-- 2. Employee immutable human-readable identifier (user_code)
ALTER TABLE tenant_users ADD COLUMN user_code VARCHAR(32);

UPDATE tenant_users
SET user_code = CONCAT('USR-', UPPER(SUBSTR(REPLACE(CAST(id AS VARCHAR(36)), '-', ''), 1, 10)))
WHERE user_code IS NULL;

ALTER TABLE tenant_users ALTER COLUMN user_code SET NOT NULL;
ALTER TABLE tenant_users ADD CONSTRAINT uq_tenant_users_user_code UNIQUE (user_code);
CREATE INDEX idx_tenant_users_user_code ON tenant_users (user_code);

-- 3. Hybrid RBAC: roles, permissions, role_permissions, and scoped tenant_user_roles
CREATE TABLE roles (
    id              UUID PRIMARY KEY,
    tenant_id       UUID         REFERENCES organizations (tenant_id),
    organization_id UUID         REFERENCES organizations (id),
    scope           VARCHAR(32)  NOT NULL,
    code            VARCHAR(64)  NOT NULL,
    name            VARCHAR(150) NOT NULL,
    description     VARCHAR(500),
    is_system       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_roles_scope_tenant_code UNIQUE (scope, tenant_id, code)
);

CREATE INDEX idx_roles_tenant_scope ON roles (tenant_id, scope);

CREATE TABLE permissions (
    id          UUID PRIMARY KEY,
    code        VARCHAR(100) NOT NULL UNIQUE,
    scope       VARCHAR(32)  NOT NULL,
    description VARCHAR(500),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE role_permissions (
    id            UUID PRIMARY KEY,
    role_id       UUID NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions (id) ON DELETE CASCADE,
    CONSTRAINT uq_role_permissions UNIQUE (role_id, permission_id)
);

CREATE INDEX idx_role_permissions_role ON role_permissions (role_id);

ALTER TABLE tenant_user_roles ADD COLUMN role_id UUID REFERENCES roles (id);
ALTER TABLE tenant_user_roles ADD COLUMN department_id UUID REFERENCES departments (id);
ALTER TABLE tenant_user_roles ADD COLUMN granted_by UUID;
ALTER TABLE tenant_user_roles ADD COLUMN granted_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_tenant_user_roles_dept ON tenant_user_roles (tenant_id, user_id, department_id);

-- Seed built-in system roles (platform & tenant templates)
INSERT INTO roles (id, tenant_id, organization_id, scope, code, name, description, is_system, created_at, updated_at) VALUES
('10000000-0000-0000-0000-000000000001', NULL, NULL, 'PLATFORM', 'ROLE_PLATFORM_SUPER_ADMIN', 'Platform Super Admin', 'Full platform administration authority', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('10000000-0000-0000-0000-000000000002', NULL, NULL, 'TENANT', 'ROLE_TENANT_ORG_ADMIN', 'Organization Admin', 'Full organization administration authority', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('10000000-0000-0000-0000-000000000003', NULL, NULL, 'TENANT', 'ROLE_TENANT_DEPT_MANAGER', 'Department Manager', 'Department-scoped team, invitation, and queue authority', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('10000000-0000-0000-0000-000000000004', NULL, NULL, 'TENANT', 'ROLE_TENANT_EMPLOYEE', 'Employee', 'Standard organization employee workflow authority', TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

-- Seed core permissions
INSERT INTO permissions (id, code, scope, description, created_at) VALUES
('20000000-0000-0000-0000-000000000001', 'PLATFORM_ORG_MANAGE', 'PLATFORM', 'Create, activate, and suspend organizations', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000002', 'PLATFORM_AUDIT_READ', 'PLATFORM', 'View platform audit logs', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000003', 'ORG_SETTINGS_READ', 'TENANT', 'View organization settings and Organization ID', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000004', 'ORG_EMPLOYEE_MANAGE', 'TENANT', 'Invite, deactivate, and reactivate employees organization-wide', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000005', 'DEPT_EMPLOYEE_MANAGE', 'TENANT', 'Invite, deactivate, and reactivate employees in authorized departments', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000006', 'TASK_REASSIGN', 'TENANT', 'Reassign pending workflow tasks', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000007', 'WORKFLOW_EXECUTE', 'TENANT', 'Create, submit, and act on workflow instances', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000008', 'RBAC_ROLE_MANAGE', 'TENANT', 'Create and assign organization-defined custom roles', CURRENT_TIMESTAMP);

-- Map default role permissions
INSERT INTO role_permissions (id, role_id, permission_id) VALUES
('30000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001'),
('30000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002'),
('30000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000003'),
('30000000-0000-0000-0000-000000000004', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000004'),
('30000000-0000-0000-0000-000000000005', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000006'),
('30000000-0000-0000-0000-000000000006', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000007'),
('30000000-0000-0000-0000-000000000007', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000008'),
('30000000-0000-0000-0000-000000000008', '10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000005'),
('30000000-0000-0000-0000-000000000009', '10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000006'),
('30000000-0000-0000-0000-000000000010', '10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000007'),
('30000000-0000-0000-0000-000000000011', '10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000007');

-- Backfill role_id for any existing tenant_user_roles rows
UPDATE tenant_user_roles
SET role_id = (
    SELECT r.id
    FROM roles r
    WHERE r.code = tenant_user_roles.role_code
      AND r.tenant_id IS NULL
)
WHERE role_id IS NULL;

-- 4. Refresh tokens (hashed, rotatable, revocable)
CREATE TABLE refresh_tokens (
    id                   UUID PRIMARY KEY,
    token_hash           VARCHAR(128) NOT NULL UNIQUE,
    family_id            UUID         NOT NULL,
    scope                VARCHAR(32)  NOT NULL,
    tenant_id            UUID,
    actor_id             UUID         NOT NULL,
    expires_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at           TIMESTAMP WITH TIME ZONE,
    revoked_reason       VARCHAR(128),
    replaced_by_token_id UUID,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_refresh_tokens_actor ON refresh_tokens (actor_id, scope, revoked_at);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);

-- 5. Password reset tokens (hashed, single-use, tenant-scoped)
CREATE TABLE password_reset_tokens (
    id         UUID PRIMARY KEY,
    token_hash VARCHAR(128) NOT NULL UNIQUE,
    tenant_id  UUID         NOT NULL REFERENCES organizations (tenant_id),
    user_id    UUID         NOT NULL REFERENCES tenant_users (id),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at    TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_password_reset_tenant_user ON password_reset_tokens (tenant_id, user_id);

-- 6. Pending task reassignment audit trail
CREATE TABLE task_reassignment_history (
    id                   UUID PRIMARY KEY,
    tenant_id            UUID         NOT NULL REFERENCES organizations (tenant_id),
    organization_id      UUID         NOT NULL REFERENCES organizations (id),
    task_id              UUID         NOT NULL REFERENCES workflow_tasks (id) ON DELETE CASCADE,
    original_assignee_id UUID,
    new_assignee_id      UUID         NOT NULL,
    reassigned_by        UUID         NOT NULL,
    reason               VARCHAR(1000),
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_task_reassignment_task ON task_reassignment_history (tenant_id, task_id, created_at DESC);
CREATE INDEX idx_task_reassignment_orig ON task_reassignment_history (tenant_id, original_assignee_id);
