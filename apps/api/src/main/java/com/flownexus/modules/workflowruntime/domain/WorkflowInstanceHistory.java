package com.flownexus.modules.workflowruntime.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_instance_history")
public class WorkflowInstanceHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "task_id")
    private UUID taskId;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(nullable = false)
    private String action;

    @Column(columnDefinition = "TEXT")
    private String comment;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected WorkflowInstanceHistory() {}

    public WorkflowInstanceHistory(UUID tenantId, UUID instanceId, UUID taskId,
                                   UUID actorId, String action, String comment) {
        this.tenantId = tenantId;
        this.instanceId = instanceId;
        this.taskId = taskId;
        this.actorId = actorId;
        this.action = action;
        this.comment = comment;
    }

    public UUID getId()         { return id; }
    public UUID getTenantId()   { return tenantId; }
    public UUID getInstanceId() { return instanceId; }
    public UUID getTaskId()     { return taskId; }
    public UUID getActorId()    { return actorId; }
    public String getAction()   { return action; }
    public String getComment()  { return comment; }
    public Instant getCreatedAt() { return createdAt; }
}
