-- Phase P-1 (LLD-03): Organization Structure Management (H2 + PostgreSQL 16.14 compatible)

CREATE TABLE business_units (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    code            VARCHAR(64)              NOT NULL,
    name            VARCHAR(200)             NOT NULL,
    description     TEXT,
    status          VARCHAR(32)              NOT NULL DEFAULT 'ACTIVE',
    archived_at     TIMESTAMP WITH TIME ZONE,
    archived_by     UUID,
    archive_reason  TEXT,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_business_units_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_business_units_tenant_code UNIQUE (tenant_id, code),
    CONSTRAINT chk_bu_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX idx_bu_tenant_status ON business_units (tenant_id, status);

CREATE TABLE branches (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    code            VARCHAR(64)              NOT NULL,
    name            VARCHAR(200)             NOT NULL,
    description     TEXT,
    status          VARCHAR(32)              NOT NULL DEFAULT 'ACTIVE',
    archived_at     TIMESTAMP WITH TIME ZONE,
    archived_by     UUID,
    archive_reason  TEXT,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_branches_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_branches_tenant_code UNIQUE (tenant_id, code),
    CONSTRAINT chk_branch_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
);

CREATE INDEX idx_branches_tenant_status ON branches (tenant_id, status);

CREATE TABLE locations (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    organization_id UUID                     NOT NULL REFERENCES organizations (id),
    branch_id       UUID,
    code            VARCHAR(64)              NOT NULL,
    name            VARCHAR(200)             NOT NULL,
    description     TEXT,
    address_line    VARCHAR(255),
    city            VARCHAR(120),
    state_region    VARCHAR(120),
    country         VARCHAR(120),
    timezone        VARCHAR(64),
    status          VARCHAR(32)              NOT NULL DEFAULT 'ACTIVE',
    archived_at     TIMESTAMP WITH TIME ZONE,
    archived_by     UUID,
    archive_reason  TEXT,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_locations_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_locations_tenant_code UNIQUE (tenant_id, code),
    CONSTRAINT chk_location_status CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT fk_locations_branch_tenant FOREIGN KEY (tenant_id, branch_id) REFERENCES branches (tenant_id, id)
);

CREATE INDEX idx_locations_tenant_status ON locations (tenant_id, status);
CREATE INDEX idx_locations_tenant_branch ON locations (tenant_id, branch_id);

CREATE TABLE department_locations (
    id            UUID                     PRIMARY KEY,
    tenant_id     UUID                     NOT NULL REFERENCES organizations (tenant_id),
    department_id UUID                     NOT NULL,
    location_id   UUID                     NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by    UUID,
    CONSTRAINT uq_dept_loc_tenant UNIQUE (tenant_id, department_id, location_id),
    CONSTRAINT fk_dl_dept_tenant FOREIGN KEY (tenant_id, department_id) REFERENCES departments (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_dl_loc_tenant FOREIGN KEY (tenant_id, location_id) REFERENCES locations (tenant_id, id)
);

CREATE INDEX idx_dl_tenant_loc ON department_locations (tenant_id, location_id);

ALTER TABLE departments ADD COLUMN business_unit_id UUID;
ALTER TABLE departments ADD COLUMN archived_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE departments ADD COLUMN archived_by UUID;
ALTER TABLE departments ADD COLUMN archive_reason TEXT;
ALTER TABLE departments ADD CONSTRAINT fk_departments_bu_tenant
    FOREIGN KEY (tenant_id, business_unit_id) REFERENCES business_units (tenant_id, id);
CREATE INDEX idx_departments_tenant_bu ON departments (tenant_id, business_unit_id);

ALTER TABLE teams ADD COLUMN location_id UUID;
ALTER TABLE teams ADD COLUMN archived_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE teams ADD COLUMN archived_by UUID;
ALTER TABLE teams ADD COLUMN archive_reason TEXT;
ALTER TABLE teams ADD CONSTRAINT fk_teams_location_tenant
    FOREIGN KEY (tenant_id, location_id) REFERENCES locations (tenant_id, id);
ALTER TABLE teams ADD CONSTRAINT fk_teams_dept_tenant
    FOREIGN KEY (tenant_id, department_id) REFERENCES departments (tenant_id, id);

ALTER TABLE tenant_users ADD COLUMN primary_business_unit_id UUID;
ALTER TABLE tenant_users ADD COLUMN primary_branch_id UUID;
ALTER TABLE tenant_users ADD COLUMN primary_location_id UUID;
ALTER TABLE tenant_users ADD CONSTRAINT fk_tu_bu_tenant
    FOREIGN KEY (tenant_id, primary_business_unit_id) REFERENCES business_units (tenant_id, id);
ALTER TABLE tenant_users ADD CONSTRAINT fk_tu_branch_tenant
    FOREIGN KEY (tenant_id, primary_branch_id) REFERENCES branches (tenant_id, id);
ALTER TABLE tenant_users ADD CONSTRAINT fk_tu_location_tenant
    FOREIGN KEY (tenant_id, primary_location_id) REFERENCES locations (tenant_id, id);

ALTER TABLE membership_history ADD COLUMN business_unit_id UUID;
ALTER TABLE membership_history ADD COLUMN branch_id UUID;
ALTER TABLE membership_history ADD COLUMN location_id UUID;
ALTER TABLE membership_history ADD CONSTRAINT chk_mh_interval
    CHECK (valid_to IS NULL OR valid_to > valid_from);
ALTER TABLE membership_history ADD CONSTRAINT fk_mh_bu_tenant
    FOREIGN KEY (tenant_id, business_unit_id) REFERENCES business_units (tenant_id, id);
ALTER TABLE membership_history ADD CONSTRAINT fk_mh_branch_tenant
    FOREIGN KEY (tenant_id, branch_id) REFERENCES branches (tenant_id, id);
ALTER TABLE membership_history ADD CONSTRAINT fk_mh_location_tenant
    FOREIGN KEY (tenant_id, location_id) REFERENCES locations (tenant_id, id);

ALTER TABLE tenant_user_role_scopes ADD CONSTRAINT fk_turs_bu_tenant
    FOREIGN KEY (tenant_id, business_unit_id) REFERENCES business_units (tenant_id, id);
ALTER TABLE tenant_user_role_scopes ADD CONSTRAINT fk_turs_branch_tenant
    FOREIGN KEY (tenant_id, branch_id) REFERENCES branches (tenant_id, id);
ALTER TABLE tenant_user_role_scopes ADD CONSTRAINT fk_turs_location_tenant
    FOREIGN KEY (tenant_id, location_id) REFERENCES locations (tenant_id, id);
