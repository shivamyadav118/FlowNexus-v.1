-- Phase 2A (LLD-04): Workflow Designer & Publisher Enhancements
-- Forward-only migration compatible with both H2 (test profile) and PostgreSQL 16.
-- Preserves V1-V18 untouched.

ALTER TABLE workflow_definitions
    ADD COLUMN category VARCHAR(100);

ALTER TABLE workflow_phases
    ADD COLUMN description TEXT;

ALTER TABLE workflow_phases
    ADD COLUMN optional_stage BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE workflow_phases
    ADD COLUMN approval_rule VARCHAR(32) NOT NULL DEFAULT 'ALL';

ALTER TABLE workflow_phases
    ADD CONSTRAINT chk_wf_phase_approval_rule CHECK (approval_rule IN ('ALL', 'ANY_ONE'));

ALTER TABLE workflow_form_fields
    ADD COLUMN visibility_json TEXT;

ALTER TABLE workflow_form_fields
    DROP CONSTRAINT chk_wf_field_type;

ALTER TABLE workflow_form_fields
    ADD CONSTRAINT chk_wf_field_type CHECK (
        field_type IN ('text', 'number', 'amount', 'date', 'dropdown', 'multi_select', 'textarea', 'file_upload')
    );

-- WF-DEC-01 (Option A): Independent workflow authoring permissions
INSERT INTO permissions (id, code, scope, description, created_at) VALUES
('20000000-0000-0000-0000-000000000009', 'WORKFLOW_DRAFT_CREATE', 'TENANT', 'Create workflow definition drafts', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000010', 'WORKFLOW_DRAFT_EDIT', 'TENANT', 'Edit workflow drafts, phases, conditions, and form fields', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000011', 'WORKFLOW_VALIDATE', 'TENANT', 'Run workflow graph validation checks', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000012', 'WORKFLOW_PUBLISH', 'TENANT', 'Publish validated workflow versions', CURRENT_TIMESTAMP),
('20000000-0000-0000-0000-000000000013', 'WORKFLOW_ARCHIVE', 'TENANT', 'Archive workflow definitions', CURRENT_TIMESTAMP);

-- Grant all 5 workflow authoring permissions to ROLE_TENANT_ORG_ADMIN (10000000-0000-0000-0000-000000000002)
-- Regular employees do NOT receive draft-creation permission by default (WF-DEC-01 Option A)
INSERT INTO role_permissions (id, role_id, permission_id) VALUES
('30000000-0000-0000-0000-000000000012', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000009'),
('30000000-0000-0000-0000-000000000013', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000010'),
('30000000-0000-0000-0000-000000000014', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000011'),
('30000000-0000-0000-0000-000000000015', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000012'),
('30000000-0000-0000-0000-000000000016', '10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000013');
