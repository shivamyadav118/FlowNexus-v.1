-- Phase 4: Drafts and Core Workflow Runtime
-- All tables are tenant-scoped. Submitted instances pin workflow_version_id immutably.

CREATE TABLE workflow_instances (
    id                       UUID                     PRIMARY KEY,
    tenant_id                UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id          UUID                     NOT NULL REFERENCES organizations (id),
    workflow_definition_id   UUID                     NOT NULL REFERENCES workflow_definitions (id),
    workflow_version_id      UUID                     REFERENCES workflow_versions (id),
    requester_id             UUID                     NOT NULL REFERENCES tenant_users (id),
    status                   VARCHAR(32)              NOT NULL DEFAULT 'DRAFT',
    current_phase_id         UUID,
    form_data_json           TEXT,
    idempotency_key          VARCHAR(128),
    rejection_reason_code    VARCHAR(100),
    rejection_explanation    TEXT,
    cancellation_category    VARCHAR(100),
    cancellation_explanation TEXT,
    sent_back_fields_json    TEXT,
    sla_started_at           TIMESTAMP WITH TIME ZONE,
    submitted_at             TIMESTAMP WITH TIME ZONE,
    completed_at             TIMESTAMP WITH TIME ZONE,
    created_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_wf_inst_status CHECK (
        status IN ('DRAFT','IN_PROGRESS','SENT_BACK','COMPLETED','REJECTED','CANCELLED')
    )
);

CREATE INDEX idx_wf_inst_tenant        ON workflow_instances (tenant_id);
CREATE INDEX idx_wf_inst_requester     ON workflow_instances (tenant_id, requester_id);
CREATE INDEX idx_wf_inst_status        ON workflow_instances (tenant_id, status);
CREATE UNIQUE INDEX uq_wf_inst_idemp   ON workflow_instances (tenant_id, requester_id, idempotency_key);

CREATE TABLE workflow_tasks (
    id                   UUID                     PRIMARY KEY,
    tenant_id            UUID                     NOT NULL REFERENCES organizations (tenant_id),
    instance_id          UUID                     NOT NULL REFERENCES workflow_instances (id) ON DELETE CASCADE,
    phase_id             UUID                     NOT NULL,
    target_department_id UUID,
    target_role_code     VARCHAR(100),
    status               VARCHAR(32)              NOT NULL DEFAULT 'QUEUED',
    assignee_id          UUID,
    claimed_at           TIMESTAMP WITH TIME ZONE,
    completed_at         TIMESTAMP WITH TIME ZONE,
    decision_comment     TEXT,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_wf_task_status CHECK (
        status IN ('QUEUED','CLAIMED','COMPLETED','REJECTED','CANCELLED','SENT_BACK')
    )
);

CREATE INDEX idx_wf_task_tenant   ON workflow_tasks (tenant_id);
CREATE INDEX idx_wf_task_instance ON workflow_tasks (instance_id);
CREATE INDEX idx_wf_task_queue    ON workflow_tasks (tenant_id, status, target_department_id, target_role_code);

CREATE TABLE workflow_instance_history (
    id          UUID                     PRIMARY KEY,
    tenant_id   UUID                     NOT NULL REFERENCES organizations (tenant_id),
    instance_id UUID                     NOT NULL REFERENCES workflow_instances (id) ON DELETE CASCADE,
    task_id     UUID,
    actor_id    UUID                     NOT NULL,
    action      VARCHAR(64)              NOT NULL,
    comment     TEXT,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_wf_hist_instance ON workflow_instance_history (instance_id, created_at);
CREATE INDEX idx_wf_hist_tenant   ON workflow_instance_history (tenant_id);
