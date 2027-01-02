-- Phase 2 & 3 (Organization Intelligence): Knowledge Store, Prompt Template Seed, and Blueprint Lifecycle
-- H2 2.2 (MODE=PostgreSQL) + PostgreSQL 16 compatible ANSI SQL.
-- Preserves V1-V33 untouched.

ALTER TABLE ai_proposal_versions
    DROP CONSTRAINT chk_ai_proposal_status;

ALTER TABLE ai_proposal_versions
    ADD CONSTRAINT chk_ai_proposal_status CHECK (
        status IN (
            'DRAFT', 'AI_GENERATED', 'VALIDATED', 'PENDING_APPROVAL', 'PENDING_REVIEW',
            'APPROVED', 'APPLIED', 'PUBLISHED', 'REJECTED', 'FAILED', 'SUPERSEDED'
        )
    );

ALTER TABLE ai_proposal_versions
    ADD COLUMN schema_version VARCHAR(16) NOT NULL DEFAULT '1.0';

ALTER TABLE ai_proposal_versions
    ADD COLUMN failure_reason TEXT;

ALTER TABLE ai_proposal_versions
    ADD COLUMN validated_at TIMESTAMP WITH TIME ZONE;

CREATE TABLE ai_knowledge_entries (
    id           UUID                     PRIMARY KEY,
    tenant_id    UUID                     REFERENCES organizations (tenant_id),
    category     VARCHAR(48)              NOT NULL,
    title        VARCHAR(200)             NOT NULL,
    content_text TEXT                     NOT NULL,
    tags         VARCHAR(255),
    source_ref   VARCHAR(255),
    active       BOOLEAN                  NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT chk_ai_know_cat CHECK (
        category IN (
            'PRODUCT_DOC', 'ARCHITECTURE', 'INDUSTRY_PATTERN',
            'ROLE_PATTERN', 'WORKFLOW_PATTERN', 'GOVERNANCE_POLICY', 'EXAMPLE_BLUEPRINT'
        )
    )
);

CREATE INDEX idx_ai_know_tenant_cat ON ai_knowledge_entries (tenant_id, category, active);

-- Seed curated FlowNexus Platform Knowledge (global, tenant_id = NULL)
INSERT INTO ai_knowledge_entries (id, tenant_id, category, title, content_text, tags, source_ref, active, created_at) VALUES
('40000000-0000-0000-0000-000000000001', NULL, 'GOVERNANCE_POLICY', 'AI Approval & Publication Policy (CONF-01 / AI-WF-DEC-01 / OS-DEC-09)',
 'AI-generated organization structures, roles, and workflows must undergo schema/dependency validation and explicit Organization Admin approval before application. Workflows are published strictly as DRAFT versions. Reporting-line hierarchy (manager_user_id / reporting_line) is deferred under OS-DEC-09 and must only appear in reportingLineCandidates.',
 'governance,approval,os-dec-09,conf-01', 'docs/architecture/FLOWNEXUS-ARCHITECTURE-DECISION-REGISTER.md', TRUE, CURRENT_TIMESTAMP),

('40000000-0000-0000-0000-000000000002', NULL, 'ARCHITECTURE', 'FlowNexus Capability & Workflow Node Architecture',
 'Workflow phases support START, FORM, HUMAN_TASK, APPROVAL, CONDITION, PARALLEL_SPLIT, JOIN, BUSINESS_OPERATION, and END. BUSINESS_OPERATION nodes may only bind to tenant-enabled READ_ONLY operations exposed by the Business Operation Registry (e.g., MFG_INVENTORY_AVAILABILITY_CHECK with MFG_INVENTORY_READ).',
 'workflow,operations,registry,architecture', 'docs/architecture/BUSINESS-OPERATION-REGISTRY-ARCHITECTURE.md', TRUE, CURRENT_TIMESTAMP),

('40000000-0000-0000-0000-000000000003', NULL, 'INDUSTRY_PATTERN', 'Adaptable Manufacturing & Enterprise Operations Patterns',
 'Manufacturing organizations typically separate Production, Quality Control, Stores & Warehouse, Purchase, Sales, Dispatch, Finance, Maintenance, and HR, while IT/Service organizations separate Engineering, QA, DevOps, Security, Product, Finance, and People Ops. Adapt departments, teams, and handoffs strictly to the company requirements.',
 'manufacturing,it,departments,patterns', 'docs/architecture/FLOWNEXUS-COMPLETE-ARCHITECTURE-MASTER-GUIDE.md', TRUE, CURRENT_TIMESTAMP),

('40000000-0000-0000-0000-000000000004', NULL, 'ROLE_PATTERN', 'Role & Permission Scoping Principles',
 'Designations are job titles only, never authorization roles. Authorization uses tenant roles (built-in ROLE_TENANT_ORG_ADMIN, ROLE_TENANT_DEPT_MANAGER, ROLE_TENANT_EMPLOYEE, or custom department/org-scoped roles) paired with least-privilege permissions such as MFG_INVENTORY_READ or WORKFLOW_VALIDATE.',
 'rbac,roles,permissions,designations', 'docs/architecture/FLOWNEXUS-FINAL-MODULE-ARCHITECTURE.md', TRUE, CURRENT_TIMESTAMP);
