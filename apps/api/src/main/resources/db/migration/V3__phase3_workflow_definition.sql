-- Phase 3: Workflow Authoring, Forms, Conditions, and Publication
-- All tables are tenant-scoped; published versions are immutable

-- ─────────────────────────────────────────────────────────────────────────────
-- workflow_definitions: top-level workflow template owned by a tenant
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE workflow_definitions (
    id                           UUID                     PRIMARY KEY,
    tenant_id                    UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id              UUID                     NOT NULL REFERENCES organizations (id),
    department_id                UUID,
    name                         VARCHAR(255)             NOT NULL,
    description                  TEXT,
    status                       VARCHAR(32)              NOT NULL DEFAULT 'DRAFT',
    current_published_version_id UUID,
    created_by                   UUID                     NOT NULL,
    created_at                   TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at                   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_wf_def_status CHECK (status IN ('DRAFT','PUBLISHED','ARCHIVED'))
);

CREATE INDEX idx_wf_def_tenant       ON workflow_definitions (tenant_id);
CREATE INDEX idx_wf_def_dept         ON workflow_definitions (tenant_id, department_id);
CREATE INDEX idx_wf_def_status       ON workflow_definitions (tenant_id, status);

-- ─────────────────────────────────────────────────────────────────────────────
-- workflow_versions: immutable snapshots; once PUBLISHED all columns are frozen
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE workflow_versions (
    id                     UUID                     PRIMARY KEY,
    tenant_id              UUID                     NOT NULL REFERENCES organizations (tenant_id),
    workflow_definition_id UUID                     NOT NULL REFERENCES workflow_definitions (id) ON DELETE CASCADE,
    version_number         INTEGER                  NOT NULL,
    status                 VARCHAR(32)              NOT NULL DEFAULT 'DRAFT',
    definition_json        TEXT,
    published_at           TIMESTAMP WITH TIME ZONE,
    published_by           UUID,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_wf_version_number UNIQUE (workflow_definition_id, version_number),
    CONSTRAINT chk_wf_ver_status    CHECK (status IN ('DRAFT','PUBLISHED'))
);

CREATE INDEX idx_wf_ver_tenant     ON workflow_versions (tenant_id);
CREATE INDEX idx_wf_ver_definition ON workflow_versions (workflow_definition_id);

ALTER TABLE workflow_definitions
    ADD CONSTRAINT fk_wf_def_current_version
    FOREIGN KEY (current_published_version_id) REFERENCES workflow_versions (id);

-- ─────────────────────────────────────────────────────────────────────────────
-- workflow_phases: nodes in the workflow DAG
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE workflow_phases (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    workflow_version_id  UUID                     NOT NULL REFERENCES workflow_versions (id) ON DELETE CASCADE,
    phase_order          INTEGER                  NOT NULL,
    node_type            VARCHAR(32)              NOT NULL,
    name                 VARCHAR(255),
    config_json          TEXT,
    target_department_id UUID,
    target_role_code     VARCHAR(100),
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_wf_phase_node_type CHECK (
        node_type IN ('START','FORM','HUMAN_TASK','APPROVAL','CONDITION','PARALLEL_SPLIT','JOIN','END')
    )
);

CREATE INDEX idx_wf_phases_version ON workflow_phases (workflow_version_id);
CREATE INDEX idx_wf_phases_tenant  ON workflow_phases (tenant_id);

-- ─────────────────────────────────────────────────────────────────────────────
-- workflow_form_fields: fields attached to a FORM node in a specific version
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE workflow_form_fields (
    id                  UUID                     PRIMARY KEY,
    tenant_id           UUID                     NOT NULL REFERENCES organizations (tenant_id),
    workflow_version_id UUID                     NOT NULL REFERENCES workflow_versions (id) ON DELETE CASCADE,
    phase_id            UUID                     NOT NULL REFERENCES workflow_phases (id) ON DELETE CASCADE,
    field_key           VARCHAR(100)             NOT NULL,
    field_type          VARCHAR(32)              NOT NULL,
    label               VARCHAR(255)             NOT NULL,
    help_text           TEXT,
    required            BOOLEAN                  NOT NULL DEFAULT FALSE,
    validation_json     TEXT,
    options_json        TEXT,
    default_value       TEXT,
    field_order         INTEGER                  NOT NULL DEFAULT 0,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_wf_field_key UNIQUE (workflow_version_id, phase_id, field_key),
    CONSTRAINT chk_wf_field_type CHECK (
        field_type IN ('text','number','amount','date','dropdown','file_upload')
    )
);

CREATE INDEX idx_wf_fields_version ON workflow_form_fields (workflow_version_id);
CREATE INDEX idx_wf_fields_phase   ON workflow_form_fields (phase_id);
CREATE INDEX idx_wf_fields_tenant  ON workflow_form_fields (tenant_id);

-- ─────────────────────────────────────────────────────────────────────────────
-- workflow_conditions: branching rules at CONDITION nodes
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE workflow_conditions (
    id                  UUID                     PRIMARY KEY,
    tenant_id           UUID                     NOT NULL REFERENCES organizations (tenant_id),
    workflow_version_id UUID                     NOT NULL REFERENCES workflow_versions (id) ON DELETE CASCADE,
    phase_id            UUID                     NOT NULL REFERENCES workflow_phases (id) ON DELETE CASCADE,
    expression          TEXT                     NOT NULL,
    true_phase_id       UUID                     NOT NULL REFERENCES workflow_phases (id),
    false_phase_id      UUID                     NOT NULL REFERENCES workflow_phases (id),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_wf_conditions_version ON workflow_conditions (workflow_version_id);
CREATE INDEX idx_wf_conditions_phase   ON workflow_conditions (phase_id);
CREATE INDEX idx_wf_conditions_tenant  ON workflow_conditions (tenant_id);
