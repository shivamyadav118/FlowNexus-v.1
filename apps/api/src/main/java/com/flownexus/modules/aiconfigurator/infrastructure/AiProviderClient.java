package com.flownexus.modules.aiconfigurator.infrastructure;

import java.math.BigDecimal;

/**
 * Abstraction for AI model invocations (always executed outside local DB transactions per CR-15).
 */
public interface AiProviderClient {

    record AiGenerationResult(
            String providerCode,
            String modelName,
            String structuredProposalJson,
            int promptTokens,
            int completionTokens,
            BigDecimal estimatedCostUsd
    ) {}

    AiGenerationResult generateProposal(String prompt, String documentContent);
}
