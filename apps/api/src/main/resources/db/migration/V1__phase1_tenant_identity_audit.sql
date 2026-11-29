-- Phase 1: Tenant, identity, authorization, revocation, and append-only audit foundation

CREATE TABLE platform_accounts (
    id              UUID PRIMARY KEY,
    normalized_email VARCHAR(255) NOT NULL UNIQUE,
    password_hash   VARCHAR(255) NOT NULL,
    display_name    VARCHAR(200) NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    token_version   BIGINT       NOT NULL DEFAULT 1,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE platform_role_assignments (
    id                  UUID PRIMARY KEY,
    platform_account_id UUID         NOT NULL REFERENCES platform_accounts (id),
    role_code           VARCHAR(64)  NOT NULL,
    granted_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE (platform_account_id, role_code)
);

CREATE TABLE organizations (
    id          UUID PRIMARY KEY,
    tenant_id   UUID         NOT NULL UNIQUE,
    name        VARCHAR(200) NOT NULL,
    status      VARCHAR(32)  NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE tenant_users (
    id                    UUID PRIMARY KEY,
    tenant_id             UUID         NOT NULL REFERENCES organizations (tenant_id),
    organization_id       UUID         NOT NULL REFERENCES organizations (id),
    normalized_email      VARCHAR(255) NOT NULL,
    password_hash         VARCHAR(255) NOT NULL,
    display_name          VARCHAR(200) NOT NULL,
    status                VARCHAR(32)  NOT NULL,
    primary_department_id UUID,
    primary_team_id       UUID,
    token_version         BIGINT       NOT NULL DEFAULT 1,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_tenant_users_tenant_email UNIQUE (tenant_id, normalized_email)
);

CREATE INDEX idx_tenant_users_tenant_id ON tenant_users (tenant_id);

CREATE TABLE tenant_user_roles (
    id        UUID PRIMARY KEY,
    tenant_id UUID        NOT NULL REFERENCES organizations (tenant_id),
    user_id   UUID        NOT NULL REFERENCES tenant_users (id),
    role_code VARCHAR(64) NOT NULL,
    CONSTRAINT uq_tenant_user_roles UNIQUE (tenant_id, user_id, role_code)
);

CREATE INDEX idx_tenant_user_roles_user ON tenant_user_roles (tenant_id, user_id);

CREATE TABLE revoked_tokens (
    jti        VARCHAR(128) PRIMARY KEY,
    scope      VARCHAR(32)  NOT NULL,
    tenant_id  UUID,
    actor_id   UUID         NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reason     VARCHAR(128) NOT NULL
);

CREATE TABLE audit_events (
    id              UUID PRIMARY KEY,
    scope           VARCHAR(32)  NOT NULL,
    tenant_id       UUID,
    organization_id UUID,
    actor_id        UUID         NOT NULL,
    actor_role      VARCHAR(128) NOT NULL,
    entity_type     VARCHAR(100) NOT NULL,
    entity_id       VARCHAR(128) NOT NULL,
    action          VARCHAR(100) NOT NULL,
    correlation_id  VARCHAR(128),
    source          VARCHAR(64)  NOT NULL,
    reason          VARCHAR(1000),
    metadata_json   TEXT,
    occurred_at     TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_audit_events_tenant_time ON audit_events (tenant_id, occurred_at DESC);
CREATE INDEX idx_audit_events_scope_time ON audit_events (scope, occurred_at DESC);
