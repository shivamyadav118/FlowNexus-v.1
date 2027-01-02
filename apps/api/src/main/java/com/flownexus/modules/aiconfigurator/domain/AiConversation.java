package com.flownexus.modules.aiconfigurator.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_conversations")
public class AiConversation {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(name = "context_type", nullable = false, length = 32)
    private String contextType = "ORG_STRUCTURE";

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    @Column(name = "attached_document_ids_json", columnDefinition = "TEXT")
    private String attachedDocumentIdsJson;

    @Column(name = "latest_proposal_id")
    private UUID latestProposalId;

    @Column(name = "model_provider", length = 64)
    private String modelProvider;

    @Column(name = "last_message_at", nullable = false)
    private Instant lastMessageAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    protected AiConversation() {
    }

    public AiConversation(
            UUID tenantId,
            UUID organizationId,
            UUID ownerUserId,
            String title,
            String contextType,
            String attachedDocumentIdsJson,
            Instant now
    ) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.ownerUserId = ownerUserId;
        this.title = title;
        this.contextType = (contextType == null || contextType.isBlank()) ? "ORG_STRUCTURE" : contextType;
        this.status = "ACTIVE";
        this.attachedDocumentIdsJson = attachedDocumentIdsJson;
        this.lastMessageAt = now;
        this.createdAt = now;
    }

    public void recordAssistantTurn(UUID proposalId, String modelProvider, String attachedDocumentIdsJson, Instant now) {
        if (proposalId != null) {
            this.latestProposalId = proposalId;
        }
        if (modelProvider != null && !modelProvider.isBlank()) {
            this.modelProvider = modelProvider;
        }
        if (attachedDocumentIdsJson != null) {
            this.attachedDocumentIdsJson = attachedDocumentIdsJson;
        }
        this.lastMessageAt = now;
    }

    public void archive(Instant now) {
        this.status = "ARCHIVED";
        this.archivedAt = now;
    }

    public UUID getId()                        { return id; }
    public UUID getTenantId()                  { return tenantId; }
    public UUID getOrganizationId()            { return organizationId; }
    public UUID getOwnerUserId()               { return ownerUserId; }
    public String getTitle()                   { return title; }
    public String getContextType()             { return contextType; }
    public String getStatus()                  { return status; }
    public String getAttachedDocumentIdsJson() { return attachedDocumentIdsJson; }
    public UUID getLatestProposalId()          { return latestProposalId; }
    public String getModelProvider()           { return modelProvider; }
    public Instant getLastMessageAt()          { return lastMessageAt; }
    public Instant getCreatedAt()              { return createdAt; }
    public Instant getArchivedAt()             { return archivedAt; }
}
