-- Approved Product Owner Decisions (PO-DEC-01, PO-DEC-02, PO-DEC-03)
-- 1. Enforce tenant-scoped uniqueness on tenant_users(tenant_id, user_code) for User ID login
ALTER TABLE tenant_users ADD CONSTRAINT uq_tenant_users_tenant_user_code UNIQUE (tenant_id, user_code);
CREATE INDEX idx_tenant_users_tenant_user_code ON tenant_users (tenant_id, user_code);

-- 2. Core Organization Configuration approval gate on organization_settings
ALTER TABLE organization_settings ADD COLUMN core_config_status VARCHAR(32) NOT NULL DEFAULT 'NOT_STARTED';
ALTER TABLE organization_settings ADD COLUMN org_structure_configured BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE organization_settings ADD COLUMN employee_designation_configured BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE organization_settings ADD COLUMN roles_configured BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE organization_settings ADD COLUMN permissions_configured BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE organization_settings ADD COLUMN access_scopes_configured BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE organization_settings ADD COLUMN core_config_approved_by UUID;
ALTER TABLE organization_settings ADD COLUMN core_config_approved_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE organization_settings ADD COLUMN core_config_rejection_reason VARCHAR(500);

ALTER TABLE organization_settings
    ADD CONSTRAINT chk_org_settings_core_config_status
        CHECK (core_config_status IN ('NOT_STARTED', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'LEGACY_GRANDFATHERED'));

-- Grandfather only pre-existing ACTIVE organizations that already have departments and users
UPDATE organization_settings os
SET core_config_status = 'LEGACY_GRANDFATHERED'
WHERE core_config_status = 'NOT_STARTED'
  AND EXISTS (
      SELECT 1 FROM organizations o
      WHERE o.tenant_id = os.tenant_id AND o.status = 'ACTIVE'
  )
  AND EXISTS (
      SELECT 1 FROM departments d WHERE d.tenant_id = os.tenant_id
  )
  AND EXISTS (
      SELECT 1 FROM tenant_users u WHERE u.tenant_id = os.tenant_id
  );
