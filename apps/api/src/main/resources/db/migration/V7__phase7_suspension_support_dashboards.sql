-- Phase 7: Organization Suspension/Reactivation Recovery, Support Access, and Dashboards

ALTER TABLE workflow_instances ADD COLUMN paused_during_suspension    BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE workflow_instances ADD COLUMN suspended_at                TIMESTAMP WITH TIME ZONE;
ALTER TABLE workflow_instances ADD COLUMN linked_previous_instance_id UUID;

CREATE TABLE support_access_sessions (
    id                               UUID                     PRIMARY KEY,
    tenant_id                        UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id                  UUID                     NOT NULL REFERENCES organizations (id),
    requested_by_platform_account_id UUID                     NOT NULL,
    access_mode                      VARCHAR(32)              NOT NULL,
    status                           VARCHAR(32)              NOT NULL,
    reason                           TEXT                     NOT NULL,
    incident_reference               VARCHAR(128),
    approved_by_org_admin_id         UUID,
    audit_reviewed_by                UUID,
    audit_reviewed_at                TIMESTAMP WITH TIME ZONE,
    expires_at                       TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at                       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_support_mode   CHECK (access_mode IN ('NORMAL_READ_ONLY','EMERGENCY')),
    CONSTRAINT chk_support_status CHECK (status IN ('PENDING_ORG_APPROVAL','ACTIVE','REVOKED','EXPIRED'))
);

CREATE INDEX idx_support_tenant ON support_access_sessions (tenant_id, status);
CREATE INDEX idx_support_actor  ON support_access_sessions (requested_by_platform_account_id, status);
