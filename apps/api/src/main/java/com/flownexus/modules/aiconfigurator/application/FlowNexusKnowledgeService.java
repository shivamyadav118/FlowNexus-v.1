package com.flownexus.modules.aiconfigurator.application;

import com.flownexus.modules.aiconfigurator.domain.AiKnowledgeEntry;
import com.flownexus.modules.aiconfigurator.infrastructure.AiKnowledgeEntryRepository;
import com.flownexus.modules.documentintelligence.application.DocumentIntelligenceService;
import com.flownexus.modules.documentintelligence.domain.DocumentChunk;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Tenant-isolated Knowledge Retrieval Service (Phase 2):
 * Combines curated global FlowNexus architecture/governance/pattern entries with tenant-specific
 * knowledge entries and uploaded DocumentChunk excerpts with source traceability.
 */
@Service
public class FlowNexusKnowledgeService {

    private final AiKnowledgeEntryRepository knowledgeRepo;
    private final DocumentIntelligenceService documentService;

    public FlowNexusKnowledgeService(
            AiKnowledgeEntryRepository knowledgeRepo,
            DocumentIntelligenceService documentService
    ) {
        this.knowledgeRepo = knowledgeRepo;
        this.documentService = documentService;
    }

    @Transactional(readOnly = true)
    public List<AiKnowledgeEntry> listVisibleKnowledge(UUID tenantId) {
        return knowledgeRepo.findActiveForTenantOrGlobal(tenantId);
    }

    @Transactional
    public AiKnowledgeEntry addTenantKnowledge(
            UUID tenantId,
            String category,
            String title,
            String contentText,
            String tags,
            String sourceRef
    ) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required for tenant knowledge");
        }
        return knowledgeRepo.save(new AiKnowledgeEntry(tenantId, category, title, contentText, tags, sourceRef));
    }

    @Transactional
    public AiKnowledgeEntry updateTenantKnowledge(UUID tenantId, UUID entryId, String title, String contentText, String tags) {
        AiKnowledgeEntry entry = knowledgeRepo.findById(entryId)
                .filter(e -> tenantId != null && tenantId.equals(e.getTenantId()))
                .orElseThrow(() -> new IllegalArgumentException("Tenant knowledge entry not found"));
        entry.update(title, contentText, tags);
        return knowledgeRepo.save(entry);
    }

    @Transactional
    public void deleteTenantKnowledge(UUID tenantId, UUID entryId) {
        AiKnowledgeEntry entry = knowledgeRepo.findById(entryId)
                .filter(e -> tenantId != null && tenantId.equals(e.getTenantId()))
                .orElseThrow(() -> new IllegalArgumentException("Tenant knowledge entry not found"));
        entry.deactivate();
        knowledgeRepo.save(entry);
    }

    @Transactional(readOnly = true)
    public String buildKnowledgeContext(UUID tenantId, String requirementsQuery, UUID primaryDocId) {
        List<AiKnowledgeEntry> entries = knowledgeRepo.findActiveForTenantOrGlobal(tenantId);
        Set<String> queryTokens = tokenize(requirementsQuery);

        List<AiKnowledgeEntry> ranked = entries.stream()
                .sorted(Comparator.comparingInt((AiKnowledgeEntry e) -> scoreEntry(e, queryTokens)).reversed())
                .limit(6)
                .toList();

        StringBuilder sb = new StringBuilder();
        for (AiKnowledgeEntry e : ranked) {
            sb.append("- [").append(e.getCategory()).append(" | id=").append(e.getId()).append("] ")
                    .append(e.getTitle()).append(": ").append(e.getContentText()).append('\n');
        }

        if (primaryDocId != null) {
            List<DocumentChunk> chunks = documentService.getChunks(tenantId, primaryDocId);
            for (int i = 0; i < Math.min(chunks.size(), 4); i++) {
                DocumentChunk chunk = chunks.get(i);
                sb.append("- [DOC_CHUNK | docId=").append(primaryDocId)
                        .append(" | chunk=").append(chunk.getChunkIndex()).append("] ")
                        .append(truncate(chunk.getContentText(), 320)).append('\n');
            }
        }
        return sb.toString();
    }

    private static int scoreEntry(AiKnowledgeEntry e, Set<String> tokens) {
        if (tokens.isEmpty()) {
            return "GOVERNANCE_POLICY".equals(e.getCategory()) ? 10 : 5;
        }
        String haystack = ((e.getTitle() == null ? "" : e.getTitle()) + " "
                + (e.getTags() == null ? "" : e.getTags()) + " "
                + (e.getContentText() == null ? "" : e.getContentText())).toLowerCase(Locale.ROOT);
        int score = "GOVERNANCE_POLICY".equals(e.getCategory()) ? 3 : 0;
        for (String tok : tokens) {
            if (haystack.contains(tok)) {
                score += 2;
            }
        }
        return score;
    }

    private static Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        Set<String> tokens = new HashSet<>();
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^a-z0-9_]+")) {
            if (raw.length() >= 3) {
                tokens.add(raw);
            }
        }
        return tokens;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
