-- Phase R5: Workflow-to-Business Operation Bindings & Execution Variables
-- H2 2.2 (MODE=PostgreSQL) + PostgreSQL 16 compatible ANSI SQL.
-- Preserves V1-V30 untouched.

ALTER TABLE workflow_definitions
    ADD CONSTRAINT uq_wf_def_tenant_id UNIQUE (tenant_id, id);

ALTER TABLE workflow_phases
    DROP CONSTRAINT chk_wf_phase_node_type;

ALTER TABLE workflow_phases
    ADD CONSTRAINT chk_wf_phase_node_type CHECK (
        node_type IN (
            'START', 'FORM', 'HUMAN_TASK', 'APPROVAL',
            'CONDITION', 'PARALLEL_SPLIT', 'JOIN',
            'BUSINESS_OPERATION', 'END'
        )
    );

ALTER TABLE workflow_instances
    ADD COLUMN execution_variables_json TEXT;

ALTER TABLE workflow_instances
    ADD COLUMN operation_evaluations_json TEXT;

CREATE TABLE business_operation_bindings (
    id                     UUID                     PRIMARY KEY,
    tenant_id              UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id        UUID                     NOT NULL REFERENCES organizations (id),
    workflow_definition_id UUID                     NOT NULL,
    workflow_node_id       VARCHAR(128)             NOT NULL,
    operation_code         VARCHAR(64)              NOT NULL,
    contract_version       INTEGER                  NOT NULL,
    input_mapping_json     TEXT                     NOT NULL,
    output_mapping_json    TEXT                     NOT NULL,
    enabled                BOOLEAN                  NOT NULL DEFAULT TRUE,
    version                BIGINT                   NOT NULL DEFAULT 0,
    created_by             UUID,
    updated_by             UUID,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_biz_op_bind_wf_def FOREIGN KEY (tenant_id, workflow_definition_id)
        REFERENCES workflow_definitions (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_biz_op_bind_wf_node UNIQUE (tenant_id, workflow_definition_id, workflow_node_id),
    CONSTRAINT chk_biz_op_bind_ver CHECK (contract_version >= 1)
);

CREATE INDEX idx_biz_op_bind_tenant_wf ON business_operation_bindings (tenant_id, workflow_definition_id);
CREATE INDEX idx_biz_op_bind_tenant_op ON business_operation_bindings (tenant_id, operation_code);
