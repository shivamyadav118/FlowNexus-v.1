-- Phase 2: Organization hierarchy, settings, membership history, and invitations

CREATE TABLE organization_settings (
    tenant_id               UUID PRIMARY KEY REFERENCES organizations (tenant_id),
    organization_id         UUID NOT NULL UNIQUE REFERENCES organizations (id),
    invitation_expiry_hours INT  NOT NULL DEFAULT 72,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE departments (
    id              UUID PRIMARY KEY,
    tenant_id       UUID         NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID         NOT NULL REFERENCES organizations (id),
    name            VARCHAR(200) NOT NULL,
    status          VARCHAR(32)  NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_departments_tenant_name UNIQUE (tenant_id, name)
);

CREATE INDEX idx_departments_tenant_status ON departments (tenant_id, status);

CREATE TABLE teams (
    id            UUID PRIMARY KEY,
    tenant_id     UUID         NOT NULL REFERENCES organizations (tenant_id),
    department_id UUID         NOT NULL REFERENCES departments (id),
    name          VARCHAR(200) NOT NULL,
    status        VARCHAR(32)  NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_teams_tenant_dept_name UNIQUE (tenant_id, department_id, name)
);

CREATE INDEX idx_teams_tenant_dept_status ON teams (tenant_id, department_id, status);

CREATE TABLE membership_history (
    id            UUID PRIMARY KEY,
    tenant_id     UUID NOT NULL REFERENCES organizations (tenant_id),
    user_id       UUID NOT NULL REFERENCES tenant_users (id),
    department_id UUID NOT NULL REFERENCES departments (id),
    team_id       UUID NOT NULL REFERENCES teams (id),
    valid_from    TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_to      TIMESTAMP WITH TIME ZONE,
    changed_by    UUID NOT NULL,
    reason        VARCHAR(500)
);

CREATE INDEX idx_membership_history_tenant_user ON membership_history (tenant_id, user_id, valid_from DESC);

CREATE TABLE invitations (
    id               UUID PRIMARY KEY,
    tenant_id        UUID         NOT NULL REFERENCES organizations (tenant_id),
    organization_id  UUID         NOT NULL REFERENCES organizations (id),
    normalized_email VARCHAR(255) NOT NULL,
    display_name     VARCHAR(200) NOT NULL,
    department_id    UUID         NOT NULL REFERENCES departments (id),
    team_id          UUID         NOT NULL REFERENCES teams (id),
    role_code        VARCHAR(64)  NOT NULL,
    token_hash       VARCHAR(128) NOT NULL UNIQUE,
    status           VARCHAR(32)  NOT NULL,
    expires_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    accepted_at      TIMESTAMP WITH TIME ZONE,
    invited_by       UUID         NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_invitations_tenant_email ON invitations (tenant_id, normalized_email, status);
