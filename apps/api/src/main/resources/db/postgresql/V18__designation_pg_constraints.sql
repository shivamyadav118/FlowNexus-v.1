-- LLD-02 Phase A: PostgreSQL 16-specific Designation constraints & interval exclusion

CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE UNIQUE INDEX uq_designations_tenant_name_ci
    ON designations (tenant_id, LOWER(name));

ALTER TABLE designations
    ADD CONSTRAINT chk_designations_code_format
        CHECK (code ~ '^[A-Z0-9][A-Z0-9_-]{1,63}$');

CREATE UNIQUE INDEX uq_emp_desig_history_current
    ON employee_designation_history (tenant_id, user_id)
    WHERE valid_to IS NULL;

ALTER TABLE employee_designation_history
    ADD CONSTRAINT ex_edh_no_overlap
        EXCLUDE USING gist (
            tenant_id WITH =,
            user_id WITH =,
            tstzrange(valid_from, COALESCE(valid_to, 'infinity'::timestamptz), '[)') WITH &&
        );
