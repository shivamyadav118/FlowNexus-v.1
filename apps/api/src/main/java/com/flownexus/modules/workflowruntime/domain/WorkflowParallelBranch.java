package com.flownexus.modules.workflowruntime.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_parallel_branches")
public class WorkflowParallelBranch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "split_phase_id", nullable = false)
    private UUID splitPhaseId;

    @Column(name = "join_phase_id")
    private UUID joinPhaseId;

    @Column(name = "branch_id", nullable = false)
    private String branchId;

    @Column(name = "target_phase_id", nullable = false)
    private UUID targetPhaseId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BranchStatus status = BranchStatus.OPEN;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "completed_at")
    private Instant completedAt;

    protected WorkflowParallelBranch() {}

    public WorkflowParallelBranch(UUID tenantId, UUID instanceId, UUID splitPhaseId,
                                  UUID joinPhaseId, String branchId, UUID targetPhaseId) {
        this.tenantId = tenantId;
        this.instanceId = instanceId;
        this.splitPhaseId = splitPhaseId;
        this.joinPhaseId = joinPhaseId;
        this.branchId = branchId;
        this.targetPhaseId = targetPhaseId;
        this.status = BranchStatus.OPEN;
    }

    public void markCompleted() {
        if (this.status == BranchStatus.OPEN) {
            this.status = BranchStatus.COMPLETED;
            this.completedAt = Instant.now();
        }
    }

    public void cancel() {
        if (this.status == BranchStatus.OPEN) {
            this.status = BranchStatus.CANCELLED;
            this.completedAt = Instant.now();
        }
    }

    public UUID getId()            { return id; }
    public UUID getTenantId()      { return tenantId; }
    public UUID getInstanceId()    { return instanceId; }
    public UUID getSplitPhaseId()  { return splitPhaseId; }
    public UUID getJoinPhaseId()   { return joinPhaseId; }
    public String getBranchId()    { return branchId; }
    public UUID getTargetPhaseId() { return targetPhaseId; }
    public BranchStatus getStatus(){ return status; }
    public Instant getCreatedAt()  { return createdAt; }
    public Instant getCompletedAt(){ return completedAt; }
}
