package com.flownexus.modules.attachments.api;

import com.flownexus.modules.attachments.application.AttachmentService;
import com.flownexus.modules.attachments.domain.Attachment;
import com.flownexus.modules.attachments.domain.ScanStatus;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@PreAuthorize("hasAuthority('SCOPE_TENANT')")
public class AttachmentController {

    private final AttachmentService service;

    public AttachmentController(AttachmentService service) {
        this.service = service;
    }

    @PostMapping("/api/instances/{instanceId}/attachments")
    public ResponseEntity<Attachment> register(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID instanceId,
            @RequestBody RegisterAttachmentRequest req) {
        Attachment created = service.registerAttachment(
                principal.tenantId(), principal.organizationId(), instanceId,
                principal.actorId(), req.fileName(), req.contentType(), req.sizeBytes());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/api/attachments/{id}/scan")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<Attachment> updateScan(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @RequestBody UpdateScanRequest req) {
        return ResponseEntity.ok(service.updateScanStatus(principal.tenantId(), id, req.scanStatus()));
    }

    @GetMapping("/api/attachments/{id}/signed-url")
    public ResponseEntity<Map<String, Object>> getSignedUrl(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.issueSignedDownloadUrl(
                principal.tenantId(), id, principal.actorId(), principal.roles()));
    }

    @GetMapping("/api/attachments/{id}/download")
    public ResponseEntity<Map<String, Object>> download(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id,
            @RequestParam long expires,
            @RequestParam String sig) {
        Attachment a = service.verifyAndGetForDownload(
                principal.tenantId(), id, principal.actorId(), principal.roles(), expires, sig);
        return ResponseEntity.ok(Map.of(
                "attachmentId", a.getId().toString(),
                "fileName", a.getFileName(),
                "contentType", a.getContentType(),
                "sizeBytes", a.getSizeBytes(),
                "status", "AUTHORIZED_STREAM_READY"
        ));
    }

    public record RegisterAttachmentRequest(String fileName, String contentType, long sizeBytes) {}
    public record UpdateScanRequest(ScanStatus scanStatus) {}
}
