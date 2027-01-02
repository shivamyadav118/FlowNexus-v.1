package com.flownexus.modules.audit.api;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.audit.domain.AuditEvent;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping("/api/audit/events")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public List<AuditEventResponse> listTenantAuditEvents() {
        UUID tenantId = TenantContext.requireTenantId();
        return auditService.findTenantScopedEvents(tenantId).stream().map(AuditEventResponse::from).toList();
    }

    @GetMapping("/api/platform/audit/events")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_PLATFORM + "') and hasAuthority('" + RoleConstants.PLATFORM_SUPER_ADMIN + "')")
    public List<AuditEventResponse> listPlatformAuditEvents() {
        TenantContext.requirePlatformPrincipal();
        return auditService.findPlatformEvents().stream().map(AuditEventResponse::from).toList();
    }

    public record AuditEventResponse(
            UUID id,
            String scope,
            UUID tenantId,
            UUID organizationId,
            UUID actorId,
            String actorRole,
            String entityType,
            String entityId,
            String action,
            String correlationId,
            String source,
            String reason,
            Instant occurredAt
    ) {
        static AuditEventResponse from(AuditEvent e) {
            return new AuditEventResponse(
                    e.getId(),
                    e.getScope().name(),
                    e.getTenantId(),
                    e.getOrganizationId(),
                    e.getActorId(),
                    e.getActorRole(),
                    e.getEntityType(),
                    e.getEntityId(),
                    e.getAction(),
                    e.getCorrelationId(),
                    e.getSource(),
                    e.getReason(),
                    e.getOccurredAt()
            );
        }
    }
}
