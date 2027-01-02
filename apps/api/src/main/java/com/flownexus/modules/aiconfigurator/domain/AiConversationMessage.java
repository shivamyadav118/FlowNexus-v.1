package com.flownexus.modules.aiconfigurator.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_conversation_messages")
public class AiConversationMessage {

    @Id
    private UUID id;

    @Column(name = "conversation_id", nullable = false, updatable = false)
    private UUID conversationId;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "sequence_no", nullable = false, updatable = false)
    private int sequenceNo;

    @Column(nullable = false, length = 16, updatable = false)
    private String role;

    @Column(name = "content_text", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String contentText;

    @Column(name = "structured_payload_json", columnDefinition = "TEXT", updatable = false)
    private String structuredPayloadJson;

    @Column(name = "generated_proposal_id", updatable = false)
    private UUID generatedProposalId;

    @Column(name = "generated_proposal_version", updatable = false)
    private Integer generatedProposalVersion;

    @Column(name = "provider_name", length = 64, updatable = false)
    private String providerName;

    @Column(name = "prompt_tokens", nullable = false, updatable = false)
    private int promptTokens;

    @Column(name = "completion_tokens", nullable = false, updatable = false)
    private int completionTokens;

    @Column(name = "latency_ms", nullable = false, updatable = false)
    private long latencyMs;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AiConversationMessage() {
    }

    public AiConversationMessage(
            UUID conversationId,
            UUID tenantId,
            int sequenceNo,
            String role,
            String contentText,
            String structuredPayloadJson,
            UUID generatedProposalId,
            Integer generatedProposalVersion,
            String providerName,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            Instant now
    ) {
        this.id = UUID.randomUUID();
        this.conversationId = conversationId;
        this.tenantId = tenantId;
        this.sequenceNo = sequenceNo;
        this.role = role;
        this.contentText = contentText;
        this.structuredPayloadJson = structuredPayloadJson;
        this.generatedProposalId = generatedProposalId;
        this.generatedProposalVersion = generatedProposalVersion;
        this.providerName = providerName;
        this.promptTokens = Math.max(0, promptTokens);
        this.completionTokens = Math.max(0, completionTokens);
        this.latencyMs = Math.max(0L, latencyMs);
        this.createdAt = now;
    }

    public UUID getId()                        { return id; }
    public UUID getConversationId()            { return conversationId; }
    public UUID getTenantId()                  { return tenantId; }
    public int getSequenceNo()                 { return sequenceNo; }
    public String getRole()                    { return role; }
    public String getContentText()             { return contentText; }
    public String getStructuredPayloadJson()   { return structuredPayloadJson; }
    public UUID getGeneratedProposalId()       { return generatedProposalId; }
    public Integer getGeneratedProposalVersion(){ return generatedProposalVersion; }
    public String getProviderName()            { return providerName; }
    public int getPromptTokens()               { return promptTokens; }
    public int getCompletionTokens()           { return completionTokens; }
    public long getLatencyMs()                 { return latencyMs; }
    public Instant getCreatedAt()              { return createdAt; }
}
