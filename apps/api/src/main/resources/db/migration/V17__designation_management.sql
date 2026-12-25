-- LLD-02 Phase A: Designation Management & Core Configuration Versioning (H2 + PostgreSQL 16 compatible)

-- 1. Extend organization_settings with optional designation flag and Core Configuration versioning
ALTER TABLE organization_settings ADD COLUMN designation_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE organization_settings ADD COLUMN core_config_version BIGINT NOT NULL DEFAULT 1;
ALTER TABLE organization_settings ADD COLUMN core_config_submitted_version BIGINT;
ALTER TABLE organization_settings ADD COLUMN core_config_approved_version BIGINT;
ALTER TABLE organization_settings ADD COLUMN core_config_invalidation_reason VARCHAR(500);

-- 2. Independent Designation entity (owned by organization module)
CREATE TABLE designations (
    id          UUID         PRIMARY KEY,
    tenant_id   UUID         NOT NULL REFERENCES organizations (tenant_id),
    code        VARCHAR(64)  NOT NULL,
    name        VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    level_order INT          NOT NULL DEFAULT 0,
    status      VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_designations_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_designations_tenant_code UNIQUE (tenant_id, code),
    CONSTRAINT chk_designations_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT chk_designations_level CHECK (level_order >= 0)
);

CREATE INDEX idx_designations_tenant_status ON designations (tenant_id, status);

-- 3. Nullable designation_id pointer on tenant_users and invitations with tenant-safe composite FKs
ALTER TABLE tenant_users ADD COLUMN designation_id UUID;
ALTER TABLE tenant_users
    ADD CONSTRAINT fk_tenant_users_designation_tenant
        FOREIGN KEY (tenant_id, designation_id) REFERENCES designations (tenant_id, id);

ALTER TABLE invitations ADD COLUMN designation_id UUID;
ALTER TABLE invitations
    ADD CONSTRAINT fk_invitations_designation_tenant
        FOREIGN KEY (tenant_id, designation_id) REFERENCES designations (tenant_id, id);

-- 4. Employee designation interval history (owned by organization module)
CREATE TABLE employee_designation_history (
    id             UUID PRIMARY KEY,
    tenant_id      UUID NOT NULL REFERENCES organizations (tenant_id),
    user_id        UUID NOT NULL,
    designation_id UUID,
    valid_from     TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_to       TIMESTAMP WITH TIME ZONE,
    changed_by     UUID NOT NULL,
    reason         VARCHAR(500),
    CONSTRAINT fk_edh_user_tenant
        FOREIGN KEY (tenant_id, user_id) REFERENCES tenant_users (tenant_id, id),
    CONSTRAINT fk_edh_designation_tenant
        FOREIGN KEY (tenant_id, designation_id) REFERENCES designations (tenant_id, id),
    CONSTRAINT chk_edh_interval CHECK (valid_to IS NULL OR valid_to >= valid_from)
);

CREATE INDEX idx_edh_tenant_user_from ON employee_designation_history (tenant_id, user_id, valid_from DESC);
