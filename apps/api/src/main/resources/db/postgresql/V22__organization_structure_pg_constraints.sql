-- Phase P-1 (LLD-03): PostgreSQL-specific Organization Structure Constraints

CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE UNIQUE INDEX uq_bu_tenant_name_lower ON business_units (tenant_id, LOWER(name));
CREATE UNIQUE INDEX uq_branch_tenant_name_lower ON branches (tenant_id, LOWER(name));
CREATE UNIQUE INDEX uq_location_tenant_name_lower ON locations (tenant_id, LOWER(name));

ALTER TABLE business_units ADD CONSTRAINT chk_bu_code_format
    CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$');
ALTER TABLE branches ADD CONSTRAINT chk_branch_code_format
    CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$');
ALTER TABLE locations ADD CONSTRAINT chk_location_code_format
    CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$');

CREATE UNIQUE INDEX uq_membership_history_current
    ON membership_history (tenant_id, user_id)
    WHERE valid_to IS NULL;

ALTER TABLE membership_history ADD CONSTRAINT ex_mh_no_overlap
    EXCLUDE USING gist (
        tenant_id WITH =,
        user_id WITH =,
        tstzrange(valid_from, COALESCE(valid_to, 'infinity'::timestamptz), '[)') WITH &&
    );
