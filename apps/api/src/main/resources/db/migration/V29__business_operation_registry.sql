-- Phase R2/R3: Business Operation Registry Configuration, Execution Receipts, and Permissions
-- H2 2.2 (MODE=PostgreSQL) + PostgreSQL 16 compatible ANSI SQL.
-- Preserves V1-V28 untouched.

CREATE TABLE business_operation_configs (
    id                      UUID                     PRIMARY KEY,
    tenant_id               UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id         UUID                     NOT NULL REFERENCES organizations (id),
    operation_code          VARCHAR(64)              NOT NULL,
    enabled                 BOOLEAN                  NOT NULL DEFAULT FALSE,
    approval_override       VARCHAR(24),
    pinned_contract_version INTEGER,
    config_json             TEXT,
    updated_by              UUID,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_biz_op_cfg_tenant_code UNIQUE (tenant_id, operation_code),
    CONSTRAINT chk_biz_op_cfg_approval CHECK (
        approval_override IS NULL OR approval_override IN ('NONE', 'OPTIONAL', 'MANDATORY')
    ),
    CONSTRAINT chk_biz_op_cfg_version CHECK (
        pinned_contract_version IS NULL OR pinned_contract_version >= 1
    )
);

CREATE INDEX idx_biz_op_cfg_tenant_enabled ON business_operation_configs (tenant_id, enabled);

CREATE TABLE business_operation_executions (
    id                 UUID                     PRIMARY KEY,
    tenant_id          UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id    UUID                     NOT NULL REFERENCES organizations (id),
    operation_code     VARCHAR(64)              NOT NULL,
    contract_version   INTEGER                  NOT NULL,
    requester_id       UUID                     NOT NULL,
    approver_id        UUID,
    system_executor_id UUID,
    idempotency_key    VARCHAR(128),
    payload_sha256     VARCHAR(64),
    status             VARCHAR(32)              NOT NULL,
    output_json        TEXT,
    error_code         VARCHAR(64),
    error_message      VARCHAR(1000),
    correlation_id     VARCHAR(128),
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_biz_op_exec_idem UNIQUE (tenant_id, operation_code, idempotency_key),
    CONSTRAINT chk_biz_op_exec_status CHECK (
        status IN ('SUCCEEDED', 'FAILED', 'REJECTED', 'CANCELLED')
    ),
    CONSTRAINT chk_biz_op_exec_version CHECK (contract_version >= 1)
);

CREATE INDEX idx_biz_op_exec_tenant_code ON business_operation_executions (tenant_id, operation_code, created_at DESC);

-- Canonical Business Operation Registry & Manufacturing Pilot permissions
INSERT INTO permissions (id, code, scope, description, created_at) VALUES
('20000000-0000-0000-0000-000000000014', 'OPERATION_REGISTRY_READ', 'TENANT', 'Discover authorized and enabled tenant business operations', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000015', 'OPERATION_CONFIG_MANAGE', 'TENANT', 'View all registered operations and configure tenant enablement policies', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000016', 'MFG_INVENTORY_READ', 'TENANT', 'Read manufacturing SKU and BOM inventory availability', CURRENT_TIMESTAMP);

-- Grant default permissions:
-- Org Admin receives Admin Config, Discovery, and Mfg Inventory Read.
-- Dept Manager & Employee receive Discovery endpoint access (still filtered strictly to enabled + authorized ops).
-- Regular employees & Dept Managers do NOT receive MFG_INVENTORY_READ or OPERATION_CONFIG_MANAGE by default.
INSERT INTO role_permissions (id, role_id, permission_id) VALUES
('30000000-0000-0000-0000-000000000017', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000014'),
('30000000-0000-0000-0000-000000000018', '10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000014'),
('30000000-0000-0000-0000-000000000021', '10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000014'),
('30000000-0000-0000-0000-000000000019', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000015'),
('30000000-0000-0000-0000-000000000020', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000016');
