package com.flownexus.modules.documentintelligence.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.documentintelligence.domain.DocumentChunk;
import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import com.flownexus.modules.documentintelligence.infrastructure.DocumentChunkRepository;
import com.flownexus.modules.documentintelligence.infrastructure.ObjectStoragePort;
import com.flownexus.modules.documentintelligence.infrastructure.UploadedDocumentRepository;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class DocumentIntelligenceService {

    private static final long MAX_FILE_BYTES = 10L * 1024L * 1024L;
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "text/plain", "text/csv", "text/markdown", "application/json", "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    );

    private final UploadedDocumentRepository docRepo;
    private final DocumentChunkRepository chunkRepo;
    private final ObjectStoragePort storagePort;
    private final NotificationService notificationService;
    private final AuditService auditService;

    public DocumentIntelligenceService(
            UploadedDocumentRepository docRepo,
            DocumentChunkRepository chunkRepo,
            ObjectStoragePort storagePort,
            NotificationService notificationService,
            AuditService auditService
    ) {
        this.docRepo = docRepo;
        this.chunkRepo = chunkRepo;
        this.storagePort = storagePort;
        this.notificationService = notificationService;
        this.auditService = auditService;
    }

    @Transactional
    public UploadedDocument ingestDocument(
            UUID tenantId,
            UUID organizationId,
            String fileName,
            String contentType,
            byte[] content,
            AuthenticatedPrincipal actor
    ) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("fileName is required");
        }
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("Document content cannot be empty");
        }
        if (content.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Document exceeds 10 MB limit");
        }
        String normType = contentType == null ? "text/plain" : contentType.trim().toLowerCase();
        if (!ALLOWED_TYPES.contains(normType)) {
            throw new IllegalArgumentException("Unsupported content type: " + normType);
        }

        // Malware scan hook (rejects EICAR test signature)
        String rawText = new String(content, StandardCharsets.UTF_8);
        if (rawText.contains("X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*")) {
            throw new IllegalArgumentException("Uploaded document failed malware scan");
        }

        String storageKey = storagePort.store(tenantId, fileName, content);
        String extractedText = extractReadableText(fileName, normType, content);

        UploadedDocument saved = docRepo.save(new UploadedDocument(
                tenantId, organizationId, fileName.trim(), normType,
                content.length, storageKey, "CLEAN", "PARSED", extractedText, actor.actorId()
        ));

        List<String> chunks = chunkText(extractedText, 1000);
        for (int i = 0; i < chunks.size(); i++) {
            chunkRepo.save(new DocumentChunk(
                    tenantId, saved.getId(), i, chunks.get(i),
                    "{\"fileName\":\"" + saved.getFileName().replace("\"", "'") + "\"}"
            ));
        }

        notificationService.recordOutboxEvent(
                tenantId, "DOCUMENT", saved.getId(), "DOCUMENT_PARSED",
                "{\"documentId\":\"" + saved.getId() + "\",\"chunks\":" + chunks.size() + "}"
        );
        auditService.recordTenantEvent(
                tenantId, organizationId, actor.actorId(),
                actor.roles().stream().findFirst().orElse("ROLE_TENANT_ORG_ADMIN"),
                "UploadedDocument", saved.getId().toString(), "DOCUMENT_INGESTED", "DOC_INTEL_API",
                "chunks=" + chunks.size()
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public List<UploadedDocument> listDocuments(UUID tenantId) {
        return docRepo.findByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional(readOnly = true)
    public UploadedDocument getDocument(UUID tenantId, UUID documentId) {
        return docRepo.findByIdAndTenantId(documentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
    }

    @Transactional(readOnly = true)
    public List<DocumentChunk> getChunks(UUID tenantId, UUID documentId) {
        getDocument(tenantId, documentId);
        return chunkRepo.findByTenantIdAndDocumentIdOrderByChunkIndexAsc(tenantId, documentId);
    }

    @Transactional(readOnly = true)
    public List<DocumentChunk> searchChunks(UUID tenantId, String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        return chunkRepo.findByTenantIdAndContentTextContainingIgnoreCase(tenantId, query.trim());
    }

    private static String extractReadableText(String fileName, String contentType, byte[] content) {
        String lowerName = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        try {
            if ("application/pdf".equals(contentType) || lowerName.endsWith(".pdf")) {
                try (PDDocument pdf = PDDocument.load(content)) {
                    String text = new PDFTextStripper().getText(pdf);
                    return normalizeExtracted(text);
                }
            }
            if ("application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(contentType)
                    || lowerName.endsWith(".docx")) {
                try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(content));
                     XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
                    return normalizeExtracted(extractor.getText());
                }
            }
            if ("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet".equals(contentType)
                    || lowerName.endsWith(".xlsx")) {
                try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(content))) {
                    DataFormatter formatter = new DataFormatter();
                    StringBuilder sb = new StringBuilder();
                    for (int s = 0; s < wb.getNumberOfSheets(); s++) {
                        Sheet sheet = wb.getSheetAt(s);
                        sb.append("Sheet: ").append(sheet.getSheetName()).append('\n');
                        for (Row row : sheet) {
                            List<String> cells = new ArrayList<>();
                            for (Cell cell : row) {
                                String val = formatter.formatCellValue(cell);
                                if (val != null && !val.isBlank()) {
                                    cells.add(val.trim());
                                }
                            }
                            if (!cells.isEmpty()) {
                                sb.append(String.join(" | ", cells)).append('\n');
                            }
                        }
                    }
                    return normalizeExtracted(sb.toString());
                }
            }
        } catch (Exception ex) {
            throw new IllegalArgumentException("Unable to extract readable text from document: " + ex.getMessage(), ex);
        }
        return normalizeExtracted(new String(content, StandardCharsets.UTF_8));
    }

    private static String normalizeExtracted(String rawText) {
        String cleaned = rawText == null ? "" : rawText.replaceAll("[\\p{Cntrl}&&[^\r\n\t]]", " ").trim();
        return cleaned.isEmpty() ? "[empty document content]" : cleaned;
    }

    private static List<String> chunkText(String text, int maxChars) {
        List<String> result = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return result;
        }
        for (int start = 0; start < text.length(); start += maxChars) {
            int end = Math.min(text.length(), start + maxChars);
            result.add(text.substring(start, end));
        }
        return result;
    }
}
