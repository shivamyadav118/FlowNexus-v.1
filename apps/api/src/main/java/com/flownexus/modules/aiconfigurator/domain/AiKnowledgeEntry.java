package com.flownexus.modules.aiconfigurator.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_knowledge_entries")
public class AiKnowledgeEntry {

    @Id
    private UUID id;

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    @Column(nullable = false, length = 48)
    private String category;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "content_text", nullable = false, columnDefinition = "TEXT")
    private String contentText;

    @Column(length = 255)
    private String tags;

    @Column(name = "source_ref", length = 255)
    private String sourceRef;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AiKnowledgeEntry() {
    }

    public AiKnowledgeEntry(
            UUID tenantId,
            String category,
            String title,
            String contentText,
            String tags,
            String sourceRef
    ) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.category = category;
        this.title = title;
        this.contentText = contentText;
        this.tags = tags;
        this.sourceRef = sourceRef;
        this.active = true;
        this.createdAt = Instant.now();
    }

    public UUID getId()           { return id; }
    public UUID getTenantId()     { return tenantId; }
    public String getCategory()   { return category; }
    public String getTitle()      { return title; }
    public String getContentText(){ return contentText; }
    public String getTags()       { return tags; }
    public String getSourceRef()  { return sourceRef; }
    public boolean isActive()     { return active; }

    public void update(String title, String contentText, String tags) {
        if (title != null && !title.isBlank()) this.title = title.trim();
        if (contentText != null && !contentText.isBlank()) this.contentText = contentText.trim();
        this.tags = tags;
    }

    public void deactivate() {
        this.active = false;
    }
    public boolean isActive()     { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
