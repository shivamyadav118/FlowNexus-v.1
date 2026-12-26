package com.flownexus.modules.workflowdefinition.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_conditions")
public class WorkflowCondition {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "workflow_version_id", nullable = false)
    private UUID workflowVersionId;

    @Column(name = "phase_id", nullable = false)
    private UUID phaseId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String expression;

    @Column(name = "true_phase_id", nullable = false)
    private UUID truePhaseId;

    @Column(name = "false_phase_id", nullable = false)
    private UUID falsePhaseId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected WorkflowCondition() {}

    public WorkflowCondition(UUID tenantId, UUID workflowVersionId, UUID phaseId,
                              String expression, UUID truePhaseId, UUID falsePhaseId) {
        this.tenantId = tenantId;
        this.workflowVersionId = workflowVersionId;
        this.phaseId = phaseId;
        this.expression = expression;
        this.truePhaseId = truePhaseId;
        this.falsePhaseId = falsePhaseId;
    }

    public void update(String expression, UUID truePhaseId, UUID falsePhaseId) {
        this.expression = expression;
        this.truePhaseId = truePhaseId;
        this.falsePhaseId = falsePhaseId;
    }

    public UUID getId()                   { return id; }
    public UUID getTenantId()             { return tenantId; }
    public UUID getWorkflowVersionId()    { return workflowVersionId; }
    public UUID getPhaseId()              { return phaseId; }
    public String getExpression()         { return expression; }
    public UUID getTruePhaseId()          { return truePhaseId; }
    public UUID getFalsePhaseId()         { return falsePhaseId; }
    public Instant getCreatedAt()         { return createdAt; }
}
