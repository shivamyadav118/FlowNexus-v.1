-- Phase P-3: Dashboard Engine Definitions, Widgets & Configurations (PostgreSQL 16.14 + H2 compatible)

CREATE TABLE dashboard_definitions (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    name            VARCHAR(200)             NOT NULL,
    description     TEXT,
    status          VARCHAR(32)              NOT NULL DEFAULT 'ACTIVE',
    created_by      UUID                     NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_dash_def_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX idx_dash_def_tenant ON dashboard_definitions (tenant_id, status);

CREATE TABLE dashboard_widgets (
    id                  UUID                     PRIMARY KEY,
    tenant_id           UUID                     NOT NULL REFERENCES organizations (tenant_id),
    dashboard_id        UUID                     NOT NULL REFERENCES dashboard_definitions (id) ON DELETE CASCADE,
    widget_type         VARCHAR(64)              NOT NULL,
    title               VARCHAR(200)             NOT NULL,
    position_order      INTEGER                  NOT NULL DEFAULT 1,
    required_permission VARCHAR(128),
    config_json         TEXT,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_dash_widget_board ON dashboard_widgets (tenant_id, dashboard_id, position_order);
