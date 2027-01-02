package com.flownexus.modules.aiconfigurator.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_proposals")
public class AiProposal {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "document_id")
    private UUID documentId;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(name = "latest_version", nullable = false)
    private int latestVersion = 1;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected AiProposal() {}

    public AiProposal(UUID tenantId, UUID organizationId, UUID documentId, String title, UUID createdBy) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.documentId = documentId;
        this.title = title;
        this.createdBy = createdBy;
        this.latestVersion = 1;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public int incrementVersion() {
        this.latestVersion += 1;
        this.updatedAt = Instant.now();
        return this.latestVersion;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getDocumentId() { return documentId; }
    public String getTitle() { return title; }
    public int getLatestVersion() { return latestVersion; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
