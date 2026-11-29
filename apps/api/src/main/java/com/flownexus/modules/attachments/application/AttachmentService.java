package com.flownexus.modules.attachments.application;

import com.flownexus.modules.attachments.domain.Attachment;
import com.flownexus.modules.attachments.domain.ScanStatus;
import com.flownexus.modules.attachments.infrastructure.AttachmentRepository;
import com.flownexus.modules.identity.application.IdentityUserService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.modules.workflowruntime.domain.WorkflowInstance;
import com.flownexus.modules.workflowruntime.domain.WorkflowTask;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import com.flownexus.sharedkernel.security.RoleConstants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
@Transactional
public class AttachmentService {

    private static final long MAX_BYTES = 10L * 1024 * 1024; // 10 MB
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "application/pdf", "image/png", "image/jpeg", "text/plain");
    private static final long SIGNED_URL_TTL_SECONDS = 300L; // 5 minutes

    private final AttachmentRepository attachmentRepo;
    private final WorkflowRuntimeService runtimeService;
    private final IdentityUserService identityUserService;
    private final byte[] signingSecret;

    public AttachmentService(AttachmentRepository attachmentRepo,
                             WorkflowRuntimeService runtimeService,
                             IdentityUserService identityUserService,
                             @Value("${flownexus.jwt.secret:default-dev-secret-change-me-32bytes-minimum}") String secret) {
        this.attachmentRepo = attachmentRepo;
        this.runtimeService = runtimeService;
        this.identityUserService = identityUserService;
        this.signingSecret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public Attachment registerAttachment(UUID tenantId, UUID organizationId, UUID instanceId,
                                         UUID uploaderId, String fileName, String contentType, long sizeBytes) {
        WorkflowInstance instance = runtimeService.getInstance(tenantId, instanceId);
        if (!instance.getRequesterId().equals(uploaderId)) {
            throw new AccessDeniedException("Only the instance requester can attach files.");
        }
        if (sizeBytes <= 0 || sizeBytes > MAX_BYTES) {
            throw new IllegalArgumentException("Attachment size must be between 1 byte and 10 MB.");
        }
        if (contentType == null || !ALLOWED_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Disallowed content type: " + contentType);
        }
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("fileName is required.");
        }

        String opaqueStorageKey = "tenants/" + tenantId + "/instances/" + instanceId + "/" + UUID.randomUUID();
        Attachment attachment = new Attachment(
                tenantId, organizationId, instanceId, uploaderId,
                fileName.trim(), contentType.toLowerCase(Locale.ROOT), sizeBytes, opaqueStorageKey);
        return attachmentRepo.save(attachment);
    }

    public Attachment updateScanStatus(UUID tenantId, UUID attachmentId, ScanStatus scanStatus) {
        Attachment attachment = attachmentRepo.findByIdAndTenantId(attachmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Attachment not found: " + attachmentId));
        attachment.updateScanStatus(scanStatus);
        return attachmentRepo.save(attachment);
    }

    public Map<String, Object> issueSignedDownloadUrl(UUID tenantId, UUID attachmentId,
                                                      UUID actorId, Set<String> actorRoles) {
        Attachment attachment = requireAuthorizedCleanAttachment(tenantId, attachmentId, actorId, actorRoles);

        long expiresAt = Instant.now().getEpochSecond() + SIGNED_URL_TTL_SECONDS;
        String sig = sign(attachment.getId(), tenantId, expiresAt);
        String url = "/api/attachments/" + attachment.getId() + "/download?expires=" + expiresAt + "&sig=" + sig;

        return Map.of(
                "attachmentId", attachment.getId().toString(),
                "fileName", attachment.getFileName(),
                "contentType", attachment.getContentType(),
                "expiresAt", expiresAt,
                "signedUrl", url
        );
    }

    @Transactional(readOnly = true)
    public Attachment verifyAndGetForDownload(UUID tenantId, UUID attachmentId,
                                              UUID actorId, Set<String> actorRoles,
                                              long expires, String sig) {
        if (Instant.now().getEpochSecond() > expires) {
            throw new AccessDeniedException("Signed URL has expired.");
        }
        String expectedSig = sign(attachmentId, tenantId, expires);
        if (sig == null || !MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8))) {
            throw new AccessDeniedException("Invalid signed URL signature.");
        }
        return requireAuthorizedCleanAttachment(tenantId, attachmentId, actorId, actorRoles);
    }

    private Attachment requireAuthorizedCleanAttachment(UUID tenantId, UUID attachmentId,
                                                        UUID actorId, Set<String> actorRoles) {
        Attachment attachment = attachmentRepo.findByIdAndTenantId(attachmentId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Attachment not found: " + attachmentId));

        if (attachment.getScanStatus() != ScanStatus.CLEAN) {
            throw new IllegalStateException("Attachment is not clean (status=" + attachment.getScanStatus() + ").");
        }

        boolean isOrgAdmin = actorRoles != null && actorRoles.contains(RoleConstants.TENANT_ORG_ADMIN);
        if (isOrgAdmin) {
            return attachment;
        }

        WorkflowInstance instance = runtimeService.getInstance(tenantId, attachment.getInstanceId());
        if (instance.getRequesterId().equals(actorId)) {
            return attachment;
        }

        // Participating department / task assignee check
        List<WorkflowTask> tasks = runtimeService.listTasks(tenantId, instance.getId());
        TenantUser actor = identityUserService.findByIdAndTenantId(actorId, tenantId).orElse(null);
        UUID actorDeptId = actor != null ? actor.getPrimaryDepartmentId() : null;

        boolean authorizedParticipant = tasks.stream().anyMatch(t ->
                actorId.equals(t.getAssigneeId()) ||
                        (actorDeptId != null && actorDeptId.equals(t.getTargetDepartmentId())));
        if (!authorizedParticipant) {
            throw new AccessDeniedException("Not authorized to access this attachment.");
        }
        return attachment;
    }

    private String sign(UUID attachmentId, UUID tenantId, long expires) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingSecret, "HmacSHA256"));
            byte[] raw = mac.doFinal((attachmentId + ":" + tenantId + ":" + expires)
                    .getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to sign attachment URL", e);
        }
    }
}
