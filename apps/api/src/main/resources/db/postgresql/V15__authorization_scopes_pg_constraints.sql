-- PostgreSQL-specific unique active scope index covering ALL typed scope columns
CREATE UNIQUE INDEX uq_turs_active_scope
    ON tenant_user_role_scopes (
        tenant_id,
        tenant_user_role_id,
        scope_type,
        department_id,
        team_id,
        business_unit_id,
        branch_id,
        location_id,
        resource_type,
        resource_id
    ) NULLS NOT DISTINCT
    WHERE scope_status = 'ACTIVE';
