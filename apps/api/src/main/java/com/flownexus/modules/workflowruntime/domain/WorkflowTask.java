package com.flownexus.modules.workflowruntime.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_tasks")
public class WorkflowTask {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "phase_id", nullable = false)
    private UUID phaseId;

    @Column(name = "target_department_id")
    private UUID targetDepartmentId;

    @Column(name = "target_role_code")
    private String targetRoleCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TaskStatus status = TaskStatus.QUEUED;

    @Column(name = "assignee_id")
    private UUID assigneeId;

    @Column(name = "claimed_at")
    private Instant claimedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "decision_comment", columnDefinition = "TEXT")
    private String decisionComment;

    @Column(name = "branch_id")
    private String branchId;

    @Column(name = "original_claimant_id")
    private UUID originalClaimantId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected WorkflowTask() {}

    public WorkflowTask(UUID tenantId, UUID instanceId, UUID phaseId,
                        UUID targetDepartmentId, String targetRoleCode) {
        this(tenantId, instanceId, phaseId, targetDepartmentId, targetRoleCode, null);
    }

    public WorkflowTask(UUID tenantId, UUID instanceId, UUID phaseId,
                        UUID targetDepartmentId, String targetRoleCode, String branchId) {
        this.tenantId = tenantId;
        this.instanceId = instanceId;
        this.phaseId = phaseId;
        this.targetDepartmentId = targetDepartmentId;
        this.targetRoleCode = targetRoleCode;
        this.branchId = branchId;
        this.status = TaskStatus.QUEUED;
    }

    public boolean isOpen() {
        return this.status == TaskStatus.QUEUED || this.status == TaskStatus.CLAIMED;
    }

    public void complete(UUID actorId, String comment) {
        if (!isOpen()) {
            throw new IllegalStateException("Task is not open: " + this.status);
        }
        Instant now = Instant.now();
        if (this.assigneeId == null) {
            this.assigneeId = actorId;
            this.claimedAt = now;
        }
        this.status = TaskStatus.COMPLETED;
        this.completedAt = now;
        this.decisionComment = comment;
        this.updatedAt = now;
    }

    public void reject(UUID actorId, String comment) {
        if (!isOpen()) {
            throw new IllegalStateException("Task is not open: " + this.status);
        }
        Instant now = Instant.now();
        if (this.assigneeId == null) {
            this.assigneeId = actorId;
            this.claimedAt = now;
        }
        this.status = TaskStatus.REJECTED;
        this.completedAt = now;
        this.decisionComment = comment;
        this.updatedAt = now;
    }

    public void sendBack(UUID actorId, String comment) {
        if (!isOpen()) {
            throw new IllegalStateException("Task is not open: " + this.status);
        }
        Instant now = Instant.now();
        if (this.assigneeId == null) {
            this.assigneeId = actorId;
            this.claimedAt = now;
        }
        this.status = TaskStatus.SENT_BACK;
        this.completedAt = now;
        this.decisionComment = comment;
        this.updatedAt = now;
    }

    public void cancel() {
        if (isOpen() || this.status == TaskStatus.SENT_BACK) {
            Instant now = Instant.now();
            this.status = TaskStatus.CANCELLED;
            this.completedAt = now;
            this.updatedAt = now;
        }
    }

    public void reassign(UUID newAssigneeId) {
        if (!isOpen()) {
            throw new IllegalStateException("Only open tasks can be reassigned.");
        }
        if (this.originalClaimantId == null && this.assigneeId != null) {
            this.originalClaimantId = this.assigneeId;
        }
        Instant now = Instant.now();
        this.assigneeId = newAssigneeId;
        this.status = TaskStatus.CLAIMED;
        if (this.claimedAt == null) {
            this.claimedAt = now;
        }
        this.updatedAt = now;
    }

    public UUID getId()                 { return id; }
    public UUID getTenantId()           { return tenantId; }
    public UUID getInstanceId()         { return instanceId; }
    public UUID getPhaseId()            { return phaseId; }
    public UUID getTargetDepartmentId() { return targetDepartmentId; }
    public String getTargetRoleCode()   { return targetRoleCode; }
    public TaskStatus getStatus()       { return status; }
    public UUID getAssigneeId()         { return assigneeId; }
    public Instant getClaimedAt()       { return claimedAt; }
    public Instant getCompletedAt()     { return completedAt; }
    public String getDecisionComment()  { return decisionComment; }
    public String getBranchId()         { return branchId; }
    public UUID getOriginalClaimantId() { return originalClaimantId; }
    public Instant getCreatedAt()       { return createdAt; }
    public Instant getUpdatedAt()       { return updatedAt; }
}
