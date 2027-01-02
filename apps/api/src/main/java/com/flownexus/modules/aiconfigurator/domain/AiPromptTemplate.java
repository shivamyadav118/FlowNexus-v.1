package com.flownexus.modules.aiconfigurator.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_prompt_templates")
public class AiPromptTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "template_code", nullable = false, length = 64)
    private String templateCode;

    @Column(name = "version_number", nullable = false)
    private int versionNumber;

    @Column(name = "prompt_body", nullable = false, columnDefinition = "TEXT")
    private String promptBody;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AiPromptTemplate() {}

    public AiPromptTemplate(String templateCode, int versionNumber, String promptBody) {
        this.templateCode = templateCode;
        this.versionNumber = versionNumber;
        this.promptBody = promptBody;
        this.active = true;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getTemplateCode() { return templateCode; }
    public int getVersionNumber() { return versionNumber; }
    public String getPromptBody() { return promptBody; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
