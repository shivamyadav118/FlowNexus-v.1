package com.flownexus.modules.aiconfigurator.infrastructure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Primary AiProviderClient routing to Gemini REST API when GEMINI_API_KEY is configured,
 * with safe fallback to DeterministicAiProviderClient when unconfigured or in offline/test environments.
 */
@Primary
@Component
public class RoutingAiProviderClient implements AiProviderClient {

    private static final Logger log = LoggerFactory.getLogger(RoutingAiProviderClient.class);

    private final GeminiAiProviderClient geminiClient;
    private final DeterministicAiProviderClient deterministicClient;
    private final String providerMode;
    private final boolean fallbackToDeterministic;

    public RoutingAiProviderClient(
            @Qualifier("geminiAiProviderClient") GeminiAiProviderClient geminiClient,
            @Qualifier("deterministicAiProviderClient") DeterministicAiProviderClient deterministicClient,
            @Value("${flownexus.ai.provider:auto}") String providerMode,
            @Value("${flownexus.ai.fallback-to-deterministic:true}") boolean fallbackToDeterministic
    ) {
        this.geminiClient = geminiClient;
        this.deterministicClient = deterministicClient;
        this.providerMode = providerMode == null ? "auto" : providerMode.trim().toLowerCase();
        this.fallbackToDeterministic = fallbackToDeterministic;
    }

    public ProviderStatus status() {
        boolean geminiConfigured = geminiClient.isConfigured();
        boolean useGemini = !"deterministic".equals(providerMode) && geminiConfigured;
        return new ProviderStatus(
                useGemini ? "GEMINI" : "DETERMINISTIC_LOCAL",
                useGemini ? geminiClient.getModel() : "flownexus-extractor-v1",
                geminiConfigured,
                fallbackToDeterministic
        );
    }

    @Override
    public AiGenerationResult generateProposal(String prompt, String documentContent) {
        if ("deterministic".equals(providerMode)) {
            return deterministicClient.generateProposal(prompt, documentContent);
        }
        if (!geminiClient.isConfigured()) {
            if ("gemini".equals(providerMode) && !fallbackToDeterministic) {
                throw new IllegalStateException("GEMINI_API_KEY is required when AI_PROVIDER=gemini");
            }
            return deterministicClient.generateProposal(prompt, documentContent);
        }
        try {
            return geminiClient.generateProposal(prompt, documentContent);
        } catch (RuntimeException ex) {
            if (fallbackToDeterministic && !"gemini".equals(providerMode)) {
                log.warn("Gemini invocation failed; falling back to deterministic extractor: {}", ex.getMessage());
                return deterministicClient.generateProposal(prompt, documentContent);
            }
            throw ex;
        }
    }

    public record ProviderStatus(
            String activeProvider,
            String activeModel,
            boolean geminiConfigured,
            boolean fallbackEnabled
    ) {}
}
