package com.flownexus.modules.platform.api;

import com.flownexus.modules.platform.application.SupportAccessService;
import com.flownexus.modules.platform.domain.SupportAccessSession;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class SupportAccessController {

    private final SupportAccessService service;

    public SupportAccessController(SupportAccessService service) {
        this.service = service;
    }

    @GetMapping("/api/platform/support-access")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<List<SupportAccessSession>> listAllForPlatform() {
        return ResponseEntity.ok(service.listAllSessions());
    }

    @PostMapping("/api/platform/support-access/request")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<SupportAccessSession> requestNormal(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestBody NormalSupportRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.requestNormalAccess(
                req.tenantId(), principal.actorId(), req.reason(), req.durationHours()));
    }

    @PostMapping("/api/platform/support-access/emergency")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<SupportAccessSession> emergency(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestBody EmergencySupportRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.activateEmergencyAccess(
                req.tenantId(), principal.actorId(), req.incidentReference(), req.reason(), req.durationHours()));
    }

    @GetMapping("/api/platform/support-access/{sessionId}/tenant-summary")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<Map<String, Object>> readTenantSummary(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID sessionId) {
        return ResponseEntity.ok(service.readTenantSummaryUnderSupportSession(sessionId, principal.actorId()));
    }

    @PostMapping("/api/platform/support-access/{sessionId}/review-audit")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<SupportAccessSession> reviewAudit(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID sessionId) {
        return ResponseEntity.ok(service.markAuditReviewed(sessionId, principal.actorId()));
    }

    @GetMapping("/api/support-access")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<List<SupportAccessSession>> listForTenant(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.listForTenant(principal.tenantId()));
    }

    @PostMapping("/api/support-access/{sessionId}/approve")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<SupportAccessSession> approve(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID sessionId) {
        return ResponseEntity.ok(service.approveByOrgAdmin(principal.tenantId(), sessionId, principal.actorId()));
    }

    @PostMapping("/api/support-access/{sessionId}/revoke")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<SupportAccessSession> revoke(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID sessionId) {
        return ResponseEntity.ok(service.revokeByOrgAdmin(principal.tenantId(), sessionId, principal.actorId()));
    }

    public record NormalSupportRequest(UUID tenantId, String reason, int durationHours) {}
    public record EmergencySupportRequest(UUID tenantId, String incidentReference, String reason, int durationHours) {}
}
