package com.flownexus.modules.workflowruntime.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "task_reassignment_history")
public class TaskReassignmentHistory {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "original_assignee_id", updatable = false)
    private UUID originalAssigneeId;

    @Column(name = "new_assignee_id", nullable = false, updatable = false)
    private UUID newAssigneeId;

    @Column(name = "reassigned_by", nullable = false, updatable = false)
    private UUID reassignedBy;

    @Column(length = 1000, updatable = false)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TaskReassignmentHistory() {
    }

    public TaskReassignmentHistory(
            UUID id,
            UUID tenantId,
            UUID organizationId,
            UUID taskId,
            UUID originalAssigneeId,
            UUID newAssigneeId,
            UUID reassignedBy,
            String reason,
            Instant createdAt
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.taskId = taskId;
        this.originalAssigneeId = originalAssigneeId;
        this.newAssigneeId = newAssigneeId;
        this.reassignedBy = reassignedBy;
        this.reason = reason;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getTaskId() { return taskId; }
    public UUID getOriginalAssigneeId() { return originalAssigneeId; }
    public UUID getNewAssigneeId() { return newAssigneeId; }
    public UUID getReassignedBy() { return reassignedBy; }
    public String getReason() { return reason; }
    public Instant getCreatedAt() { return createdAt; }
}
