package com.flownexus.modules.workflowdefinition.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_versions")
public class WorkflowVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "workflow_definition_id", nullable = false)
    private UUID workflowDefinitionId;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WorkflowVersionStatus status = WorkflowVersionStatus.DRAFT;

    @Column(name = "definition_json", columnDefinition = "TEXT")
    private String definitionJson;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected WorkflowVersion() {}

    public WorkflowVersion(UUID tenantId, UUID workflowDefinitionId, int versionNumber) {
        this.tenantId = tenantId;
        this.workflowDefinitionId = workflowDefinitionId;
        this.versionNumber = versionNumber;
        this.status = WorkflowVersionStatus.DRAFT;
    }

    /** Called once during publish; afterwards this object is immutable from a business perspective. */
    public void publish(UUID publishedBy, String definitionJson) {
        if (this.status == WorkflowVersionStatus.PUBLISHED) {
            throw new IllegalStateException("Version is already published and is immutable.");
        }
        this.status = WorkflowVersionStatus.PUBLISHED;
        this.publishedBy = publishedBy;
        this.publishedAt = Instant.now();
        this.definitionJson = definitionJson;
    }

    public UUID getId()                      { return id; }
    public UUID getTenantId()                { return tenantId; }
    public UUID getWorkflowDefinitionId()    { return workflowDefinitionId; }
    public int getVersionNumber()            { return versionNumber; }
    public WorkflowVersionStatus getStatus() { return status; }
    public String getDefinitionJson()        { return definitionJson; }
    public Instant getPublishedAt()          { return publishedAt; }
    public UUID getPublishedBy()             { return publishedBy; }
    public Instant getCreatedAt()            { return createdAt; }
}
