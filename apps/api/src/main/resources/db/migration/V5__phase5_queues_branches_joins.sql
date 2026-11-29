-- Phase 5: Role Queues, Conditional Paths, Parallel Branches, and Joins

ALTER TABLE workflow_tasks ADD COLUMN branch_id            VARCHAR(64);
ALTER TABLE workflow_tasks ADD COLUMN original_claimant_id UUID;

CREATE TABLE workflow_parallel_branches (
    id              UUID                     PRIMARY KEY,
    tenant_id       UUID                     NOT NULL REFERENCES organizations (tenant_id),
    instance_id     UUID                     NOT NULL REFERENCES workflow_instances (id) ON DELETE CASCADE,
    split_phase_id  UUID                     NOT NULL,
    join_phase_id   UUID,
    branch_id       VARCHAR(64)              NOT NULL,
    target_phase_id UUID                     NOT NULL,
    status          VARCHAR(32)              NOT NULL DEFAULT 'OPEN',
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at    TIMESTAMP WITH TIME ZONE,
    CONSTRAINT chk_wf_branch_status CHECK (status IN ('OPEN','COMPLETED','CANCELLED'))
);

CREATE INDEX idx_wf_branch_instance ON workflow_parallel_branches (instance_id, split_phase_id);
CREATE INDEX idx_wf_branch_tenant   ON workflow_parallel_branches (tenant_id);
