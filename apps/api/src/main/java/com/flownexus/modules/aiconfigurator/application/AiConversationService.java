package com.flownexus.modules.aiconfigurator.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.aiconfigurator.domain.AiConversation;
import com.flownexus.modules.aiconfigurator.domain.AiConversationMessage;
import com.flownexus.modules.aiconfigurator.domain.AiProposalVersion;
import com.flownexus.modules.aiconfigurator.infrastructure.AiConversationMessageRepository;
import com.flownexus.modules.aiconfigurator.infrastructure.AiConversationRepository;
import com.flownexus.modules.aiconfigurator.infrastructure.AiProviderClient;
import com.flownexus.modules.documentintelligence.application.DocumentIntelligenceService;
import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.AuthorizationEvaluator;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

/**
 * Persistent, tenant- and user-owned multi-turn AI conversations (preserving CR-15 and CONF-01 / AI-WF-DEC-01).
 */
@Service
public class AiConversationService {

    private final AiConversationRepository conversationRepo;
    private final AiConversationMessageRepository messageRepo;
    private final AiConfiguratorService configuratorService;
    private final DocumentIntelligenceService documentService;
    private final GeminiOrchestrationService orchestrationService;
    private final FlowNexusKnowledgeService knowledgeService;
    private final CapabilityContextService capabilityContextService;
    private final AuthorizationEvaluator authorizationEvaluator;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    public AiConversationService(
            AiConversationRepository conversationRepo,
            AiConversationMessageRepository messageRepo,
            AiConfiguratorService configuratorService,
            DocumentIntelligenceService documentService,
            GeminiOrchestrationService orchestrationService,
            FlowNexusKnowledgeService knowledgeService,
            CapabilityContextService capabilityContextService,
            AuthorizationEvaluator authorizationEvaluator,
            ObjectMapper objectMapper,
            TransactionTemplate txTemplate
    ) {
        this.conversationRepo = conversationRepo;
        this.messageRepo = messageRepo;
        this.configuratorService = configuratorService;
        this.documentService = documentService;
        this.orchestrationService = orchestrationService;
        this.knowledgeService = knowledgeService;
        this.capabilityContextService = capabilityContextService;
        this.authorizationEvaluator = authorizationEvaluator;
        this.objectMapper = objectMapper;
        this.txTemplate = txTemplate;
    }

    @Transactional
    public AiConversation createConversation(
            AuthenticatedPrincipal actor,
            String title,
            String contextType,
            List<UUID> documentIds
    ) {
        authorizationEvaluator.requireAccess(
                actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(actor.tenantId()));

        List<UUID> validatedDocIds = validateDocumentIds(actor.tenantId(), documentIds);
        String cleanTitle = (title == null || title.isBlank())
                ? "AI Configuration Session"
                : title.trim();
        if (cleanTitle.length() > 160) {
            cleanTitle = cleanTitle.substring(0, 160);
        }

        AiConversation created = new AiConversation(
                actor.tenantId(),
                actor.organizationId(),
                actor.actorId(),
                cleanTitle,
                normalizeContextType(contextType),
                serializeIds(validatedDocIds),
                Instant.now()
        );
        return conversationRepo.save(created);
    }

    @Transactional(readOnly = true)
    public List<AiConversation> listConversations(AuthenticatedPrincipal actor) {
        return conversationRepo.findByTenantIdAndOwnerUserIdAndStatusOrderByLastMessageAtDesc(
                actor.tenantId(), actor.actorId(), "ACTIVE");
    }

    @Transactional(readOnly = true)
    public List<AiConversationMessage> listMessages(AuthenticatedPrincipal actor, UUID conversationId) {
        requireOwnedConversation(actor, conversationId);
        return messageRepo.findByTenantIdAndConversationIdOrderBySequenceNoAsc(actor.tenantId(), conversationId);
    }

    @Transactional
    public AiConversation archiveConversation(AuthenticatedPrincipal actor, UUID conversationId) {
        AiConversation conv = requireOwnedConversation(actor, conversationId);
        conv.archive(Instant.now());
        return conversationRepo.save(conv);
    }

    /**
     * Two-phase turn execution (CR-15):
     * 1) Persist USER turn in Tx 1,
     * 2) Invoke AI provider OUTSIDE DB transaction,
     * 3) Persist immutable proposal + ASSISTANT turn in Tx 2.
     */
    public TurnOutcome sendTurn(
            AuthenticatedPrincipal actor,
            UUID conversationId,
            String promptText,
            UUID documentId,
            String proposalTitle
    ) {
        authorizationEvaluator.requireAccess(
                actor, "ORG_EMPLOYEE_MANAGE", ResourceTargetDescriptor.forOrganization(actor.tenantId()));

        if (promptText == null || promptText.isBlank()) {
            throw new IllegalArgumentException("promptText is required");
        }
        String cleanPrompt = promptText.trim();

        // Phase 1: Validate ownership, merge document attachment, build context & save USER turn
        TurnContext prep = txTemplate.execute(status -> {
            AiConversation conv = requireOwnedConversation(actor, conversationId);
            if (!"ACTIVE".equals(conv.getStatus())) {
                throw new IllegalStateException("Archived conversations are read-only");
            }

            List<UUID> docIds = parseIds(conv.getAttachedDocumentIdsJson());
            if (documentId != null) {
                documentService.getDocument(actor.tenantId(), documentId);
                if (!docIds.contains(documentId)) {
                    docIds.add(documentId);
                }
            }

            List<AiConversationMessage> prior = messageRepo
                    .findByTenantIdAndConversationIdOrderBySequenceNoAsc(actor.tenantId(), conversationId);
            int nextSeq = prior.isEmpty() ? 1 : prior.get(prior.size() - 1).getSequenceNo() + 1;

            AiConversationMessage userMsg = messageRepo.save(new AiConversationMessage(
                    conversationId,
                    actor.tenantId(),
                    nextSeq,
                    "USER",
                    cleanPrompt,
                    null,
                    null,
                    null,
                    null,
                    0,
                    0,
                    0L,
                    Instant.now()
            ));

            StringBuilder docTextBuilder = new StringBuilder();
            for (UUID docId : docIds) {
                UploadedDocument doc = documentService.getDocument(actor.tenantId(), docId);
                if (doc.getExtractedText() != null && !doc.getExtractedText().isBlank()) {
                    docTextBuilder.append("=== Document: ").append(doc.getFileName()).append(" ===\n")
                            .append(doc.getExtractedText()).append("\n\n");
                }
            }
            if (docTextBuilder.isEmpty()) {
                docTextBuilder.append(cleanPrompt);
            }

            List<String> recentHistory = new ArrayList<>();
            int start = Math.max(0, prior.size() - 6);
            for (int i = start; i < prior.size(); i++) {
                AiConversationMessage m = prior.get(i);
                recentHistory.add(m.getRole() + ": " + m.getContentText());
            }

            UUID anchorDocId = documentId != null
                    ? documentId
                    : (docIds.isEmpty()
                            ? documentService.ingestDocument(
                                    actor.tenantId(), actor.organizationId(),
                                    "ai-turn-" + Instant.now().toEpochMilli() + ".txt",
                                    "text/plain",
                                    cleanPrompt.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                                    actor).getId()
                            : docIds.get(docIds.size() - 1));
            if (!docIds.contains(anchorDocId)) {
                docIds.add(anchorDocId);
            }

            String knowledgeContext = knowledgeService.buildKnowledgeContext(
                    actor.tenantId(), cleanPrompt, anchorDocId);
            String capabilityContext = capabilityContextService.formatCapabilityContext(actor);

            return new TurnContext(
                    conv.getTitle(),
                    docIds,
                    anchorDocId,
                    nextSeq + 1,
                    userMsg,
                    recentHistory,
                    cleanPrompt,
                    docTextBuilder.toString(),
                    knowledgeContext,
                    capabilityContext
            );
        });

        // Phase 2: Invoke GeminiOrchestrationService OUTSIDE any DB transaction (CR-15)
        GeminiOrchestrationService.OrchestrationOutcome orchOutcome =
                orchestrationService.orchestrateOrganizationBlueprint(
                        new GeminiOrchestrationService.OrchestrationRequest(
                                actor.tenantId(),
                                null,
                                prep.userRequirements(),
                                prep.documentContext(),
                                prep.knowledgeContext(),
                                prep.capabilityContext(),
                                prep.recentHistory()
                        )
                );
        AiProviderClient.AiGenerationResult aiResult = orchOutcome.result();
        long latencyMs = orchOutcome.latencyMs();

        // Phase 3: Persist immutable proposal version + ASSISTANT message
        String effectiveTitle = (proposalTitle != null && !proposalTitle.isBlank())
                ? proposalTitle.trim()
                : prep.conversationTitle();
        AiProposalVersion version = configuratorService.persistGeneratedProposal(
                actor.tenantId(),
                actor.organizationId(),
                prep.anchorDocumentId(),
                effectiveTitle,
                aiResult,
                actor
        );

        String summary = buildAssistantSummary(aiResult, version);

        AiConversationMessage assistantMsg = txTemplate.execute(status -> {
            AiConversation conv = requireOwnedConversation(actor, conversationId);
            Instant now = Instant.now();
            conv.recordAssistantTurn(
                    version.getProposalId(),
                    aiResult.providerCode() + "/" + aiResult.modelName(),
                    serializeIds(prep.docIds()),
                    now
            );
            conversationRepo.save(conv);

            return messageRepo.save(new AiConversationMessage(
                    conversationId,
                    actor.tenantId(),
                    prep.assistantSequenceNo(),
                    "ASSISTANT",
                    summary,
                    aiResult.structuredProposalJson(),
                    version.getProposalId(),
                    version.getVersionNumber(),
                    aiResult.providerCode() + "/" + aiResult.modelName(),
                    aiResult.promptTokens(),
                    aiResult.completionTokens(),
                    latencyMs,
                    now
            ));
        });

        return new TurnOutcome(prep.userMessage(), assistantMsg, version);
    }

    private AiConversation requireOwnedConversation(AuthenticatedPrincipal actor, UUID conversationId) {
        return conversationRepo.findByIdAndTenantIdAndOwnerUserId(conversationId, actor.tenantId(), actor.actorId())
                .orElseThrow(() -> new ResourceNotFoundException("AI conversation not found: " + conversationId));
    }

    private List<UUID> validateDocumentIds(UUID tenantId, List<UUID> documentIds) {
        List<UUID> out = new ArrayList<>();
        if (documentIds == null) {
            return out;
        }
        for (UUID docId : documentIds) {
            if (docId != null && !out.contains(docId)) {
                documentService.getDocument(tenantId, docId);
                out.add(docId);
            }
        }
        return out;
    }

    private String serializeIds(List<UUID> ids) {
        try {
            return objectMapper.writeValueAsString(ids == null ? List.of() : ids);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private List<UUID> parseIds(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return new ArrayList<>(objectMapper.readValue(json, new TypeReference<List<UUID>>() {}));
        } catch (Exception ex) {
            return new ArrayList<>();
        }
    }

    private String buildAssistantSummary(AiProviderClient.AiGenerationResult aiResult, AiProposalVersion version) {
        try {
            JsonNode root = objectMapper.readTree(aiResult.structuredProposalJson());
            String summary = root.path("assistantSummary").asText("").trim();
            if (!summary.isEmpty()) {
                return summary + " (Proposal v" + version.getVersionNumber() + " ready for review.)";
            }
            int deptCount = root.path("organizationStructure").path("departments").size();
            int wfCount = root.path("workflows").size();
            return "Prepared immutable proposal v" + version.getVersionNumber()
                    + " (" + aiResult.providerCode() + ") with "
                    + deptCount + " department(s) and " + wfCount + " workflow(s) for human review.";
        } catch (Exception ignored) {
            return "Prepared immutable proposal v" + version.getVersionNumber() + " for human review.";
        }
    }

    private static String normalizeContextType(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ORG_STRUCTURE";
        }
        String u = raw.trim().toUpperCase(Locale.ROOT);
        if (Set.of("ORG_STRUCTURE", "WORKFLOW_DESIGN", "GENERAL_OPS").contains(u)) {
            return u;
        }
        return "ORG_STRUCTURE";
    }

    private record TurnContext(
            String conversationTitle,
            List<UUID> docIds,
            UUID anchorDocumentId,
            int assistantSequenceNo,
            AiConversationMessage userMessage,
            List<String> recentHistory,
            String userRequirements,
            String documentContext,
            String knowledgeContext,
            String capabilityContext
    ) {}

    public record TurnOutcome(
            AiConversationMessage userMessage,
            AiConversationMessage assistantMessage,
            AiProposalVersion generatedVersion
    ) {}
}
