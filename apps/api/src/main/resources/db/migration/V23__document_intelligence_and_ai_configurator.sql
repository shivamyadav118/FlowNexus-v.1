-- Phase P-2: Document Intelligence & AI Configurator (PostgreSQL 16.14 + H2 compatible)

CREATE TABLE uploaded_documents (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    file_name       VARCHAR(255)             NOT NULL,
    content_type    VARCHAR(128)             NOT NULL,
    size_bytes      BIGINT                   NOT NULL,
    storage_key     VARCHAR(512)             NOT NULL,
    scan_status     VARCHAR(32)              NOT NULL DEFAULT 'CLEAN',
    parse_status    VARCHAR(32)              NOT NULL DEFAULT 'PARSED',
    extracted_text  TEXT,
    uploaded_by     UUID                     NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_updoc_scan CHECK (scan_status IN ('PENDING', 'CLEAN', 'INFECTED')),
    CONSTRAINT chk_updoc_parse CHECK (parse_status IN ('PENDING', 'PARSED', 'FAILED'))
);

CREATE INDEX idx_updoc_tenant_created ON uploaded_documents (tenant_id, created_at);

CREATE TABLE document_chunks (
    id            UUID                     PRIMARY KEY,
    tenant_id     UUID                     NOT NULL REFERENCES organizations (tenant_id),
    document_id   UUID                     NOT NULL REFERENCES uploaded_documents (id) ON DELETE CASCADE,
    chunk_index   INTEGER                  NOT NULL,
    content_text  TEXT                     NOT NULL,
    metadata_json TEXT,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_doc_chunk_idx UNIQUE (tenant_id, document_id, chunk_index)
);

CREATE TABLE ai_provider_configs (
    id            UUID                     PRIMARY KEY,
    tenant_id     UUID,
    provider_code VARCHAR(64)              NOT NULL,
    model_name    VARCHAR(128)             NOT NULL,
    enabled       BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE ai_prompt_templates (
    id              UUID                     PRIMARY KEY,
    template_code   VARCHAR(64)              NOT NULL,
    version_number  INTEGER                  NOT NULL,
    prompt_body     TEXT                     NOT NULL,
    active          BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_ai_prompt_ver UNIQUE (template_code, version_number)
);

CREATE TABLE ai_proposals (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    document_id     UUID                     REFERENCES uploaded_documents (id),
    title           VARCHAR(255)             NOT NULL,
    latest_version  INTEGER                  NOT NULL DEFAULT 1,
    created_by      UUID                     NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_ai_proposals_tenant ON ai_proposals (tenant_id, created_at);

CREATE TABLE ai_proposal_versions (
    id                     UUID                     PRIMARY KEY,
    tenant_id              UUID                     NOT NULL REFERENCES organizations (tenant_id),
    proposal_id            UUID                     NOT NULL REFERENCES ai_proposals (id) ON DELETE CASCADE,
    version_number         INTEGER                  NOT NULL,
    status                 VARCHAR(32)              NOT NULL DEFAULT 'PENDING_REVIEW',
    proposal_json          TEXT                     NOT NULL,
    validation_report_json TEXT,
    idempotency_key        VARCHAR(128),
    created_by             UUID                     NOT NULL,
    approved_by            UUID,
    approved_at            TIMESTAMP WITH TIME ZONE,
    rejected_by            UUID,
    rejected_at            TIMESTAMP WITH TIME ZONE,
    rejection_reason       TEXT,
    published_by           UUID,
    published_at           TIMESTAMP WITH TIME ZONE,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_ai_proposal_ver UNIQUE (tenant_id, proposal_id, version_number),
    CONSTRAINT uq_ai_proposal_idem UNIQUE (tenant_id, idempotency_key),
    CONSTRAINT chk_ai_proposal_status CHECK (status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'SUPERSEDED', 'PUBLISHED'))
);

CREATE TABLE ai_usage_logs (
    id                UUID                     PRIMARY KEY,
    tenant_id         UUID                     NOT NULL REFERENCES organizations (tenant_id),
    proposal_id       UUID,
    provider_code     VARCHAR(64)              NOT NULL,
    model_name        VARCHAR(128)             NOT NULL,
    prompt_tokens     INTEGER                  NOT NULL DEFAULT 0,
    completion_tokens INTEGER                  NOT NULL DEFAULT 0,
    estimated_cost_usd NUMERIC(12, 6)          NOT NULL DEFAULT 0,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_ai_usage_tenant ON ai_usage_logs (tenant_id, created_at);
