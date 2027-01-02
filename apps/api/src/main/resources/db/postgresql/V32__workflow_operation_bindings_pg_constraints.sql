-- PostgreSQL 16.14 specific constraints for Workflow Business Operation Bindings (Pattern A)

CREATE UNIQUE INDEX uq_biz_op_bind_enabled_pg
    ON business_operation_bindings (tenant_id, workflow_definition_id, workflow_node_id)
    WHERE enabled = TRUE;

ALTER TABLE business_operation_bindings
    ADD CONSTRAINT chk_biz_op_bind_code_format
    CHECK (operation_code ~ '^[A-Z][A-Z0-9_]{2,63}$');

ALTER TABLE business_operation_bindings
    ADD CONSTRAINT chk_biz_op_bind_node_nonblank
    CHECK (length(btrim(workflow_node_id)) > 0);
