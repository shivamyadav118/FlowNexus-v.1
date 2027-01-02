package com.flownexus.modules.notifications.api;

import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.notifications.domain.Notification;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping("/api/notifications")
    @PreAuthorize("hasAuthority('SCOPE_TENANT')")
    public ResponseEntity<List<Notification>> listMine(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.listForUser(principal.tenantId(), principal.actorId()));
    }

    @PostMapping("/api/notifications/{id}/read")
    @PreAuthorize("hasAuthority('SCOPE_TENANT')")
    public ResponseEntity<Notification> markRead(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.markRead(principal.tenantId(), principal.actorId(), id));
    }

    @GetMapping("/api/outbox/pending")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<List<OutboxEvent>> listPendingOutbox(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.listPendingOutbox(principal.tenantId()));
    }

    @PostMapping("/api/outbox/dispatch")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<Map<String, Integer>> dispatchOutbox(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        int count = service.dispatchPendingOutbox(principal.tenantId());
        return ResponseEntity.ok(Map.of("dispatched", count));
    }

    @PostMapping("/api/outbox/{id}/replay")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and (hasAuthority('ROLE_TENANT_ORG_ADMIN') or hasAuthority('OUTBOX_DLQ_REPLAY'))")
    public ResponseEntity<OutboxEvent> replayTenantDeadLetter(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        String role = principal.roles().stream().findFirst().orElse("ROLE_TENANT_ORG_ADMIN");
        return ResponseEntity.ok(service.replayTenantDeadLetter(
                principal.tenantId(), principal.organizationId(), principal.actorId(), role, id));
    }

    @PostMapping("/api/platform/outbox/{id}/replay")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<OutboxEvent> replayPlatformDeadLetter(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(service.replayPlatformDeadLetter(principal.actorId(), id));
    }

    @GetMapping("/api/platform/outbox/metrics")
    @PreAuthorize("hasAuthority('SCOPE_PLATFORM') and hasAuthority('ROLE_PLATFORM_SUPER_ADMIN')")
    public ResponseEntity<Map<String, Long>> getOutboxMetrics() {
        return ResponseEntity.ok(service.getOutboxMetrics());
    }
}
