package com.flownexus.modules.documentintelligence.api;

import com.flownexus.modules.documentintelligence.application.DocumentIntelligenceService;
import com.flownexus.modules.documentintelligence.domain.DocumentChunk;
import com.flownexus.modules.documentintelligence.domain.UploadedDocument;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/documents")
public class DocumentIntelligenceController {

    private final DocumentIntelligenceService service;

    public DocumentIntelligenceController(DocumentIntelligenceService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DocumentResponse uploadMultipart(@RequestPart("file") MultipartFile file) throws IOException {
        var principal = TenantContext.requireTenantPrincipal();
        return DocumentResponse.from(service.ingestDocument(
                principal.tenantId(), principal.organizationId(),
                file.getOriginalFilename(), file.getContentType(), file.getBytes(), principal));
    }

    @PostMapping(value = "/text", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public DocumentResponse uploadText(@Valid @RequestBody TextUploadRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DocumentResponse.from(service.ingestDocument(
                principal.tenantId(), principal.organizationId(),
                req.fileName(), req.contentType() != null ? req.contentType() : "text/plain",
                req.content().getBytes(StandardCharsets.UTF_8), principal));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<DocumentResponse> list() {
        return service.listDocuments(TenantContext.requireTenantId()).stream().map(DocumentResponse::from).toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public DocumentResponse get(@PathVariable UUID id) {
        return DocumentResponse.from(service.getDocument(TenantContext.requireTenantId(), id));
    }

    @GetMapping("/{id}/chunks")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<ChunkResponse> chunks(@PathVariable UUID id) {
        return service.getChunks(TenantContext.requireTenantId(), id).stream().map(ChunkResponse::from).toList();
    }

    @GetMapping("/search")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<ChunkResponse> search(@RequestParam("q") String q) {
        return service.searchChunks(TenantContext.requireTenantId(), q).stream().map(ChunkResponse::from).toList();
    }

    public record TextUploadRequest(@NotBlank String fileName, String contentType, @NotBlank String content) {}

    public record DocumentResponse(UUID id, UUID tenantId, String fileName, String contentType, long sizeBytes, String scanStatus, String parseStatus, Instant createdAt) {
        static DocumentResponse from(UploadedDocument d) {
            return new DocumentResponse(d.getId(), d.getTenantId(), d.getFileName(), d.getContentType(), d.getSizeBytes(), d.getScanStatus(), d.getParseStatus(), d.getCreatedAt());
        }
    }

    public record ChunkResponse(UUID id, UUID documentId, int chunkIndex, String contentText) {
        static ChunkResponse from(DocumentChunk c) {
            return new ChunkResponse(c.getId(), c.getDocumentId(), c.getChunkIndex(), c.getContentText());
        }
    }
}
