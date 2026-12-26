package com.flownexus.modules.workflowdefinition.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_definitions")
public class WorkflowDefinition {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(nullable = false)
    private String name;

    private String description;

    @Column(length = 100)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WorkflowDefinitionStatus status = WorkflowDefinitionStatus.DRAFT;

    @Column(name = "current_published_version_id")
    private UUID currentPublishedVersionId;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected WorkflowDefinition() {}

    public WorkflowDefinition(UUID tenantId, UUID organizationId, UUID departmentId,
                               String name, String description, UUID createdBy) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.departmentId = departmentId;
        this.name = name;
        this.description = description;
        this.createdBy = createdBy;
        this.status = WorkflowDefinitionStatus.DRAFT;
    }

    public void markPublished(UUID versionId) {
        this.status = WorkflowDefinitionStatus.PUBLISHED;
        this.currentPublishedVersionId = versionId;
        this.updatedAt = Instant.now();
    }

    public void archive() {
        this.status = WorkflowDefinitionStatus.ARCHIVED;
        this.updatedAt = Instant.now();
    }

    public void updateDraft(String name, String description, UUID departmentId) {
        updateDraft(name, description, departmentId, this.category);
    }

    public void updateDraft(String name, String description, UUID departmentId, String category) {
        if (this.status != WorkflowDefinitionStatus.DRAFT) {
            throw new IllegalStateException("Only DRAFT definitions can be edited directly.");
        }
        this.name = name;
        this.description = description;
        this.departmentId = departmentId;
        this.category = category;
        this.updatedAt = Instant.now();
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public UUID getId()                          { return id; }
    public UUID getTenantId()                    { return tenantId; }
    public UUID getOrganizationId()              { return organizationId; }
    public UUID getDepartmentId()                { return departmentId; }
    public String getName()                      { return name; }
    public String getDescription()               { return description; }
    public String getCategory()                  { return category; }
    public WorkflowDefinitionStatus getStatus()  { return status; }
    public UUID getCurrentPublishedVersionId()   { return currentPublishedVersionId; }
    public UUID getCreatedBy()                   { return createdBy; }
    public Instant getCreatedAt()                { return createdAt; }
    public Instant getUpdatedAt()                { return updatedAt; }
}
