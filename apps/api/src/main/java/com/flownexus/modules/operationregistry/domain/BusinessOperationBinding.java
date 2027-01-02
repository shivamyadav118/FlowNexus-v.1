package com.flownexus.modules.operationregistry.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "business_operation_bindings")
public class BusinessOperationBinding {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "workflow_definition_id", nullable = false, updatable = false)
    private UUID workflowDefinitionId;

    @Column(name = "workflow_node_id", nullable = false, length = 128, updatable = false)
    private String workflowNodeId;

    @Column(name = "operation_code", nullable = false, length = 64)
    private String operationCode;

    @Column(name = "contract_version", nullable = false)
    private int contractVersion;

    @Column(name = "input_mapping_json", nullable = false, columnDefinition = "TEXT")
    private String inputMappingJson;

    @Column(name = "output_mapping_json", nullable = false, columnDefinition = "TEXT")
    private String outputMappingJson;

    @Column(nullable = false)
    private boolean enabled = true;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BusinessOperationBinding() {
    }

    public BusinessOperationBinding(
            UUID tenantId,
            UUID organizationId,
            UUID workflowDefinitionId,
            String workflowNodeId,
            String operationCode,
            int contractVersion,
            String inputMappingJson,
            String outputMappingJson,
            boolean enabled,
            UUID actorId,
            Instant now
    ) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.workflowDefinitionId = workflowDefinitionId;
        this.workflowNodeId = workflowNodeId;
        this.operationCode = operationCode;
        this.contractVersion = contractVersion;
        this.inputMappingJson = inputMappingJson;
        this.outputMappingJson = outputMappingJson;
        this.enabled = enabled;
        this.createdBy = actorId;
        this.updatedBy = actorId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(
            String operationCode,
            int contractVersion,
            String inputMappingJson,
            String outputMappingJson,
            boolean enabled,
            UUID actorId,
            Instant now
    ) {
        this.operationCode = operationCode;
        this.contractVersion = contractVersion;
        this.inputMappingJson = inputMappingJson;
        this.outputMappingJson = outputMappingJson;
        this.enabled = enabled;
        this.updatedBy = actorId;
        this.updatedAt = now;
    }

    public UUID getId()                    { return id; }
    public UUID getTenantId()              { return tenantId; }
    public UUID getOrganizationId()        { return organizationId; }
    public UUID getWorkflowDefinitionId()  { return workflowDefinitionId; }
    public String getWorkflowNodeId()      { return workflowNodeId; }
    public String getOperationCode()       { return operationCode; }
    public int getContractVersion()        { return contractVersion; }
    public String getInputMappingJson()    { return inputMappingJson; }
    public String getOutputMappingJson()   { return outputMappingJson; }
    public boolean isEnabled()             { return enabled; }
    public long getVersion()               { return version; }
    public UUID getCreatedBy()             { return createdBy; }
    public UUID getUpdatedBy()             { return updatedBy; }
    public Instant getCreatedAt()          { return createdAt; }
    public Instant getUpdatedAt()          { return updatedAt; }
}
