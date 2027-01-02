-- Phase AI-1: Persistent Multi-Turn AI Conversations & Message History
-- H2 2.2 (MODE=PostgreSQL) + PostgreSQL 16 compatible ANSI SQL.
-- Preserves V1-V32 untouched.

CREATE TABLE ai_conversations (
    id                         UUID                     PRIMARY KEY,
    tenant_id                  UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id            UUID                     NOT NULL REFERENCES organizations (id),
    owner_user_id              UUID                     NOT NULL REFERENCES tenant_users (id),
    title                      VARCHAR(160)             NOT NULL,
    context_type               VARCHAR(32)              NOT NULL DEFAULT 'ORG_STRUCTURE',
    status                     VARCHAR(24)              NOT NULL DEFAULT 'ACTIVE',
    attached_document_ids_json TEXT,
    latest_proposal_id         UUID,
    model_provider             VARCHAR(64),
    last_message_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    archived_at                TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_ai_conv_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT chk_ai_conv_context CHECK (context_type IN ('ORG_STRUCTURE', 'WORKFLOW_DESIGN', 'GENERAL_OPS'))
);

CREATE INDEX idx_ai_conv_tenant_owner_last
    ON ai_conversations (tenant_id, owner_user_id, status, last_message_at DESC);

CREATE TABLE ai_conversation_messages (
    id                         UUID                     PRIMARY KEY,
    conversation_id            UUID                     NOT NULL REFERENCES ai_conversations (id) ON DELETE CASCADE,
    tenant_id                  UUID                     NOT NULL REFERENCES organizations (tenant_id),
    sequence_no                INTEGER                  NOT NULL,
    role                       VARCHAR(16)              NOT NULL,
    content_text               TEXT                     NOT NULL,
    structured_payload_json    TEXT,
    generated_proposal_id      UUID,
    generated_proposal_version INTEGER,
    provider_name              VARCHAR(64),
    prompt_tokens              INTEGER                  NOT NULL DEFAULT 0,
    completion_tokens          INTEGER                  NOT NULL DEFAULT 0,
    latency_ms                 BIGINT                   NOT NULL DEFAULT 0,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_ai_conv_msg_seq UNIQUE (conversation_id, sequence_no),
    CONSTRAINT chk_ai_msg_role CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM_SUMMARY'))
);

CREATE INDEX idx_ai_msg_tenant_conv_seq
    ON ai_conversation_messages (tenant_id, conversation_id, sequence_no ASC);
