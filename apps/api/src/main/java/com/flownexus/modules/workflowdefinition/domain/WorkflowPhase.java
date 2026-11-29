package com.flownexus.modules.workflowdefinition.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_phases")
public class WorkflowPhase {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "workflow_version_id", nullable = false)
    private UUID workflowVersionId;

    @Column(name = "phase_order", nullable = false)
    private int phaseOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "node_type", nullable = false)
    private NodeType nodeType;

    private String name;

    @Column(name = "config_json", columnDefinition = "TEXT")
    private String configJson;

    @Column(name = "target_department_id")
    private UUID targetDepartmentId;

    @Column(name = "target_role_code")
    private String targetRoleCode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected WorkflowPhase() {}

    public WorkflowPhase(UUID tenantId, UUID workflowVersionId, int phaseOrder,
                          NodeType nodeType, String name, String configJson,
                          UUID targetDepartmentId, String targetRoleCode) {
        this.tenantId = tenantId;
        this.workflowVersionId = workflowVersionId;
        this.phaseOrder = phaseOrder;
        this.nodeType = nodeType;
        this.name = name;
        this.configJson = configJson;
        this.targetDepartmentId = targetDepartmentId;
        this.targetRoleCode = targetRoleCode;
    }

    public UUID getId()                   { return id; }
    public UUID getTenantId()             { return tenantId; }
    public UUID getWorkflowVersionId()    { return workflowVersionId; }
    public int getPhaseOrder()            { return phaseOrder; }
    public NodeType getNodeType()         { return nodeType; }
    public String getName()               { return name; }
    public String getConfigJson()         { return configJson; }
    public UUID getTargetDepartmentId()   { return targetDepartmentId; }
    public String getTargetRoleCode()     { return targetRoleCode; }
    public Instant getCreatedAt()         { return createdAt; }
}
