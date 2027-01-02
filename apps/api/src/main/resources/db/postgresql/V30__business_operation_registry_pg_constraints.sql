-- PostgreSQL 16.14 specific constraints for Business Operation Registry (Pattern A)

CREATE UNIQUE INDEX uq_biz_op_cfg_enabled_pg
    ON business_operation_configs (tenant_id, operation_code)
    WHERE enabled = TRUE;

CREATE UNIQUE INDEX uq_biz_op_exec_idem_pg
    ON business_operation_executions (tenant_id, operation_code, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

ALTER TABLE business_operation_configs
    ADD CONSTRAINT chk_biz_op_code_format
    CHECK (operation_code ~ '^[A-Z][A-Z0-9_]{2,63}$');

ALTER TABLE business_operation_executions
    ADD CONSTRAINT chk_biz_op_exec_code_format
    CHECK (operation_code ~ '^[A-Z][A-Z0-9_]{2,63}$');
