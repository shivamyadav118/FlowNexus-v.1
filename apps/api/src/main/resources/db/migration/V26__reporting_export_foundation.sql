-- Phase P-5: Reporting, Export Jobs, Execution History & Schedules (PostgreSQL 16.14 + H2 compatible)

CREATE TABLE report_definitions (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id      UUID                     NOT NULL REFERENCES organizations (id),
    report_key           VARCHAR(96)              NOT NULL,
    name                 VARCHAR(200)             NOT NULL,
    description          TEXT,
    category             VARCHAR(48)              NOT NULL,
    data_source          VARCHAR(64)              NOT NULL,
    columns_json         TEXT                     NOT NULL,
    default_filters_json TEXT,
    sort_field           VARCHAR(64),
    sort_direction       VARCHAR(8)               NOT NULL DEFAULT 'DESC',
    group_by_field       VARCHAR(64),
    output_format        VARCHAR(16)              NOT NULL DEFAULT 'CSV',
    visibility_scope     VARCHAR(32)              NOT NULL DEFAULT 'ORG_ADMIN',
    status               VARCHAR(24)              NOT NULL DEFAULT 'ACTIVE',
    created_by           UUID                     NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_report_def_tenant_key UNIQUE (tenant_id, report_key),
    CONSTRAINT chk_report_def_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT chk_report_def_fmt CHECK (output_format IN ('CSV', 'XLSX', 'PDF'))
);

CREATE INDEX idx_report_def_tenant_cat ON report_definitions (tenant_id, category, status);

CREATE TABLE report_export_jobs (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL,
    organization_id      UUID                     NOT NULL,
    report_definition_id UUID,
    report_key           VARCHAR(96)              NOT NULL,
    category             VARCHAR(48)              NOT NULL,
    output_format        VARCHAR(16)              NOT NULL,
    filters_json         TEXT,
    idempotency_key      VARCHAR(128),
    status               VARCHAR(24)              NOT NULL,
    attempt_count        INTEGER                  NOT NULL DEFAULT 0,
    max_attempts         INTEGER                  NOT NULL DEFAULT 3,
    locked_by            VARCHAR(128),
    lease_expires_at     TIMESTAMP WITH TIME ZONE,
    row_count            BIGINT                   NOT NULL DEFAULT 0,
    file_name            VARCHAR(255),
    content_type         VARCHAR(128),
    byte_size            BIGINT,
    storage_key          VARCHAR(512),
    failure_reason       TEXT,
    requested_by         UUID                     NOT NULL,
    requester_roles      VARCHAR(255)             NOT NULL DEFAULT 'ROLE_TENANT_EMPLOYEE',
    started_at           TIMESTAMP WITH TIME ZONE,
    completed_at         TIMESTAMP WITH TIME ZONE,
    expires_at           TIMESTAMP WITH TIME ZONE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_report_job_idem UNIQUE (tenant_id, requested_by, idempotency_key),
    CONSTRAINT chk_report_job_status CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED', 'EXPIRED')),
    CONSTRAINT chk_report_job_fmt CHECK (output_format IN ('CSV', 'XLSX', 'PDF'))
);

CREATE INDEX idx_report_jobs_tenant_req ON report_export_jobs (tenant_id, requested_by, created_at);
CREATE INDEX idx_report_jobs_poll ON report_export_jobs (status, lease_expires_at, created_at);

CREATE TABLE report_execution_logs (
    id            UUID                     PRIMARY KEY,
    tenant_id     UUID                     NOT NULL,
    report_key    VARCHAR(96)              NOT NULL,
    category      VARCHAR(48)              NOT NULL,
    executed_by   UUID                     NOT NULL,
    filters_json  TEXT,
    row_count     BIGINT                   NOT NULL,
    duration_ms   BIGINT                   NOT NULL,
    status        VARCHAR(24)              NOT NULL,
    error_message TEXT,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_report_exec_status CHECK (status IN ('SUCCESS', 'FAILED'))
);

CREATE INDEX idx_report_exec_tenant ON report_execution_logs (tenant_id, created_at);

CREATE TABLE report_schedules (
    id                    UUID                     PRIMARY KEY,
    tenant_id             UUID                     NOT NULL REFERENCES organizations (tenant_id),
    report_definition_id  UUID                     NOT NULL REFERENCES report_definitions (id) ON DELETE CASCADE,
    frequency             VARCHAR(24)              NOT NULL,
    timezone              VARCHAR(64)              NOT NULL DEFAULT 'UTC',
    output_format         VARCHAR(16)              NOT NULL DEFAULT 'CSV',
    recipient_emails_json TEXT                     NOT NULL,
    active                BOOLEAN                  NOT NULL DEFAULT TRUE,
    owner_id              UUID                     NOT NULL,
    last_run_at           TIMESTAMP WITH TIME ZONE,
    next_run_at           TIMESTAMP WITH TIME ZONE,
    last_status           VARCHAR(24),
    last_error            TEXT,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_report_sched_freq CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY')),
    CONSTRAINT chk_report_sched_fmt CHECK (output_format IN ('CSV', 'XLSX', 'PDF'))
);

CREATE INDEX idx_report_sched_due ON report_schedules (active, next_run_at);
