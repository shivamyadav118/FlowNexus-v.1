package com.flownexus.modules.sla.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "sla_trackers")
public class SlaTracker {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "instance_id", nullable = false)
    private UUID instanceId;

    @Column(name = "task_id")
    private UUID taskId;

    @Column(name = "phase_id")
    private UUID phaseId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "reminder_at", nullable = false)
    private Instant reminderAt;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SlaStatus status = SlaStatus.ACTIVE;

    @Column(name = "reminded_at")
    private Instant remindedAt;

    @Column(name = "breached_at")
    private Instant breachedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected SlaTracker() {}

    public SlaTracker(UUID tenantId, UUID instanceId, UUID taskId, UUID phaseId,
                      Instant startedAt, Instant reminderAt, Instant dueAt) {
        this.tenantId = tenantId;
        this.instanceId = instanceId;
        this.taskId = taskId;
        this.phaseId = phaseId;
        this.startedAt = startedAt;
        this.reminderAt = reminderAt;
        this.dueAt = dueAt;
        this.status = SlaStatus.ACTIVE;
    }

    public void markReminded(Instant now) {
        if (this.status == SlaStatus.ACTIVE) {
            this.status = SlaStatus.REMINDED;
            this.remindedAt = now;
        }
    }

    public void markBreached(Instant now) {
        if (this.status == SlaStatus.ACTIVE || this.status == SlaStatus.REMINDED) {
            this.status = SlaStatus.BREACHED;
            this.breachedAt = now;
        }
    }

    public void markCompleted(Instant now) {
        if (this.status != SlaStatus.COMPLETED) {
            this.status = SlaStatus.COMPLETED;
            this.completedAt = now;
        }
    }

    public UUID getId()           { return id; }
    public UUID getTenantId()     { return tenantId; }
    public UUID getInstanceId()   { return instanceId; }
    public UUID getTaskId()       { return taskId; }
    public UUID getPhaseId()      { return phaseId; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getReminderAt(){ return reminderAt; }
    public Instant getDueAt()     { return dueAt; }
    public SlaStatus getStatus()  { return status; }
    public Instant getRemindedAt(){ return remindedAt; }
    public Instant getBreachedAt(){ return breachedAt; }
    public Instant getCompletedAt(){ return completedAt; }
}
