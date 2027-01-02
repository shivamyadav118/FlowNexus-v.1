package com.flownexus.modules.aiconfigurator.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_usage_logs")
public class AiUsageLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "proposal_id")
    private UUID proposalId;

    @Column(name = "provider_code", nullable = false, length = 64)
    private String providerCode;

    @Column(name = "model_name", nullable = false, length = 128)
    private String modelName;

    @Column(name = "prompt_tokens", nullable = false)
    private int promptTokens;

    @Column(name = "completion_tokens", nullable = false)
    private int completionTokens;

    @Column(name = "estimated_cost_usd", nullable = false, precision = 12, scale = 6)
    private BigDecimal estimatedCostUsd;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AiUsageLog() {}

    public AiUsageLog(
            UUID tenantId, UUID proposalId, String providerCode, String modelName,
            int promptTokens, int completionTokens, BigDecimal estimatedCostUsd
    ) {
        this.tenantId = tenantId;
        this.proposalId = proposalId;
        this.providerCode = providerCode;
        this.modelName = modelName;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.estimatedCostUsd = estimatedCostUsd;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getProposalId() { return proposalId; }
    public String getProviderCode() { return providerCode; }
    public String getModelName() { return modelName; }
    public int getPromptTokens() { return promptTokens; }
    public int getCompletionTokens() { return completionTokens; }
    public BigDecimal getEstimatedCostUsd() { return estimatedCostUsd; }
    public Instant getCreatedAt() { return createdAt; }
}
