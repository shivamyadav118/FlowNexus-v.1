-- Phase 9 Security Remediation: TenantUserRoleScope & ReactivationChallenge (H2 + PostgreSQL compatible)

ALTER TABLE departments ADD CONSTRAINT uq_departments_tenant_id UNIQUE (tenant_id, id);
ALTER TABLE teams ADD CONSTRAINT uq_teams_tenant_id UNIQUE (tenant_id, id);
ALTER TABLE tenant_users ADD CONSTRAINT uq_tenant_users_tenant_id UNIQUE (tenant_id, id);
ALTER TABLE tenant_user_roles ADD CONSTRAINT uq_tenant_user_roles_tenant_id UNIQUE (tenant_id, id);

CREATE TABLE tenant_user_role_scopes (
    id                  UUID PRIMARY KEY,
    tenant_id           UUID                     NOT NULL REFERENCES organizations (tenant_id),
    tenant_user_role_id UUID                     NOT NULL,
    scope_status        VARCHAR(32)              NOT NULL,
    scope_type          VARCHAR(32),
    department_id       UUID,
    team_id             UUID,
    business_unit_id    UUID,
    branch_id           UUID,
    location_id         UUID,
    resource_type       VARCHAR(64),
    resource_id         UUID,
    backfill_source     VARCHAR(64),
    granted_by          UUID,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_turs_role_tenant FOREIGN KEY (tenant_id, tenant_user_role_id)
        REFERENCES tenant_user_roles (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_turs_dept_tenant FOREIGN KEY (tenant_id, department_id)
        REFERENCES departments (tenant_id, id),
    CONSTRAINT fk_turs_team_tenant FOREIGN KEY (tenant_id, team_id)
        REFERENCES teams (tenant_id, id),
    CONSTRAINT chk_turs_status CHECK (scope_status IN ('ACTIVE', 'PENDING_SCOPE_REVIEW', 'REVOKED')),
    CONSTRAINT chk_turs_scope_consistency CHECK (
        (
            scope_status = 'PENDING_SCOPE_REVIEW'
            AND scope_type IS NULL
            AND department_id IS NULL
            AND team_id IS NULL
            AND business_unit_id IS NULL
            AND branch_id IS NULL
            AND location_id IS NULL
            AND resource_type IS NULL
            AND resource_id IS NULL
        )
        OR (
            scope_status IN ('ACTIVE', 'REVOKED')
            AND (
                (scope_type IN ('ORGANIZATION', 'ASSIGNED_ONLY', 'REQUESTER_OWNED')
                    AND department_id IS NULL AND team_id IS NULL AND business_unit_id IS NULL
                    AND branch_id IS NULL AND location_id IS NULL AND resource_type IS NULL AND resource_id IS NULL)
                OR (scope_type = 'DEPARTMENT'
                    AND department_id IS NOT NULL AND team_id IS NULL AND business_unit_id IS NULL
                    AND branch_id IS NULL AND location_id IS NULL AND resource_type IS NULL AND resource_id IS NULL)
                OR (scope_type = 'TEAM'
                    AND team_id IS NOT NULL AND department_id IS NULL AND business_unit_id IS NULL
                    AND branch_id IS NULL AND location_id IS NULL AND resource_type IS NULL AND resource_id IS NULL)
                OR (scope_type = 'BUSINESS_UNIT'
                    AND business_unit_id IS NOT NULL AND department_id IS NULL AND team_id IS NULL
                    AND branch_id IS NULL AND location_id IS NULL AND resource_type IS NULL AND resource_id IS NULL)
                OR (scope_type = 'BRANCH'
                    AND branch_id IS NOT NULL AND department_id IS NULL AND team_id IS NULL
                    AND business_unit_id IS NULL AND location_id IS NULL AND resource_type IS NULL AND resource_id IS NULL)
                OR (scope_type = 'LOCATION'
                    AND location_id IS NOT NULL AND department_id IS NULL AND team_id IS NULL
                    AND business_unit_id IS NULL AND branch_id IS NULL AND resource_type IS NULL AND resource_id IS NULL)
                OR (scope_type = 'RESOURCE'
                    AND resource_type IS NOT NULL AND resource_id IS NOT NULL AND department_id IS NULL
                    AND team_id IS NULL AND business_unit_id IS NULL AND branch_id IS NULL AND location_id IS NULL)
            )
        )
    )
);

CREATE INDEX idx_turs_tenant_role ON tenant_user_role_scopes (tenant_id, tenant_user_role_id, scope_status);

-- Idempotent fail-closed legacy backfill using roles relationship
INSERT INTO tenant_user_role_scopes (
    id, tenant_id, tenant_user_role_id, scope_status, scope_type,
    department_id, backfill_source, granted_by, created_at
)
SELECT
    tur.id,
    tur.tenant_id,
    tur.id,
    CASE
        WHEN r.code = 'ROLE_TENANT_ORG_ADMIN' AND r.scope = 'TENANT' THEN 'ACTIVE'
        WHEN tur.department_id IS NOT NULL THEN 'ACTIVE'
        ELSE 'PENDING_SCOPE_REVIEW'
    END,
    CASE
        WHEN r.code = 'ROLE_TENANT_ORG_ADMIN' AND r.scope = 'TENANT' THEN 'ORGANIZATION'
        WHEN tur.department_id IS NOT NULL THEN 'DEPARTMENT'
        ELSE NULL
    END,
    CASE
        WHEN r.code = 'ROLE_TENANT_ORG_ADMIN' AND r.scope = 'TENANT' THEN NULL
        ELSE tur.department_id
    END,
    CASE
        WHEN r.code = 'ROLE_TENANT_ORG_ADMIN' AND r.scope = 'TENANT' THEN 'V14_ORG_ADMIN_RULE'
        WHEN tur.department_id IS NOT NULL THEN 'V14_EXPLICIT_DEPT'
        ELSE 'V14_AMBIGUOUS_PENDING'
    END,
    tur.granted_by,
    CURRENT_TIMESTAMP
FROM tenant_user_roles tur
LEFT JOIN roles r ON r.id = tur.role_id
WHERE NOT EXISTS (
    SELECT 1 FROM tenant_user_role_scopes s WHERE s.tenant_user_role_id = tur.id
);

CREATE TABLE reactivation_challenges (
    id            UUID PRIMARY KEY,
    tenant_id     UUID                     NOT NULL,
    user_id       UUID                     NOT NULL,
    token_hash    VARCHAR(128)             NOT NULL UNIQUE,
    status        VARCHAR(32)              NOT NULL,
    attempt_count INT                      NOT NULL DEFAULT 0,
    expires_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_reactivation_user_tenant FOREIGN KEY (tenant_id, user_id)
        REFERENCES tenant_users (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT chk_reactivation_status CHECK (status IN ('PENDING', 'USED', 'EXPIRED', 'REVOKED'))
);

CREATE INDEX idx_reactivation_tenant_user ON reactivation_challenges (tenant_id, user_id, status);
