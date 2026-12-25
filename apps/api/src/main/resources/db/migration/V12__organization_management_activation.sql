-- Phase 5.2: Organization Management Backend Foundation
-- 1. Extend organizations with company metadata & activation timestamp
-- 2. Create organization_activation_tokens (separate from employee invitations; invitations.department_id/team_id remain NOT NULL)

ALTER TABLE organizations ADD COLUMN legal_name    VARCHAR(255);
ALTER TABLE organizations ADD COLUMN industry      VARCHAR(120);
ALTER TABLE organizations ADD COLUMN country       VARCHAR(100);
ALTER TABLE organizations ADD COLUMN timezone      VARCHAR(64);
ALTER TABLE organizations ADD COLUMN contact_email VARCHAR(255);
ALTER TABLE organizations ADD COLUMN activated_at  TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_organizations_status   ON organizations (status);
CREATE INDEX idx_organizations_industry ON organizations (industry);

CREATE TABLE organization_activation_tokens (
    id                               UUID PRIMARY KEY,
    tenant_id                        UUID         NOT NULL REFERENCES organizations (tenant_id),
    organization_id                  UUID         NOT NULL REFERENCES organizations (id),
    normalized_email                 VARCHAR(255) NOT NULL,
    display_name                     VARCHAR(200) NOT NULL,
    token_hash                       VARCHAR(128) NOT NULL UNIQUE,
    status                           VARCHAR(32)  NOT NULL,
    expires_at                       TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at                          TIMESTAMP WITH TIME ZONE,
    created_by_platform_account_id   UUID         NOT NULL,
    created_at                       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_org_activation_status CHECK (status IN ('PENDING', 'USED', 'REVOKED', 'EXPIRED'))
);

CREATE INDEX idx_org_activation_tenant_status ON organization_activation_tokens (tenant_id, status);
CREATE INDEX idx_org_activation_org_status    ON organization_activation_tokens (organization_id, status);
