package com.flownexus.modules.sla.api;

import com.flownexus.modules.sla.application.SlaService;
import com.flownexus.modules.sla.domain.SlaPolicy;
import com.flownexus.modules.sla.domain.SlaTracker;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/sla")
@PreAuthorize("hasAuthority('SCOPE_TENANT')")
public class SlaController {

    private final SlaService service;

    public SlaController(SlaService service) {
        this.service = service;
    }

    @PutMapping("/policy")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<SlaPolicy> upsertPolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestBody UpsertSlaPolicyRequest req) {
        return ResponseEntity.ok(service.upsertPolicy(
                principal.tenantId(), principal.organizationId(),
                req.timezone(), req.workStartHour(), req.workEndHour(),
                req.defaultDueHours(), req.reminderBeforeHours()));
    }

    @GetMapping("/policy")
    public ResponseEntity<SlaPolicy> getPolicy(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.getPolicy(principal.tenantId(), principal.organizationId()));
    }

    @GetMapping("/trackers")
    public ResponseEntity<List<SlaTracker>> listTrackers(
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        return ResponseEntity.ok(service.listTrackers(principal.tenantId()));
    }

    @PostMapping("/evaluate")
    @PreAuthorize("hasAuthority('SCOPE_TENANT') and hasAuthority('ROLE_TENANT_ORG_ADMIN')")
    public ResponseEntity<List<SlaTracker>> evaluate(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestBody(required = false) EvaluateSlaRequest req) {
        Instant atTime = (req != null && req.atTime() != null) ? req.atTime() : Instant.now();
        return ResponseEntity.ok(service.evaluateSlaAt(principal.tenantId(), atTime));
    }

    public record UpsertSlaPolicyRequest(String timezone, int workStartHour, int workEndHour,
                                         int defaultDueHours, int reminderBeforeHours) {}
    public record EvaluateSlaRequest(Instant atTime) {}
}
