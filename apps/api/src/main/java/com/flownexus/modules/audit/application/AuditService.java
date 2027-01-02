package com.flownexus.modules.audit.application;

import com.flownexus.modules.audit.domain.AuditEvent;
import com.flownexus.modules.audit.domain.AuditScope;
import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class AuditService {

    private final AuditEventRepository repository;

    public AuditService(AuditEventRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public AuditEvent recordTenantEvent(
            UUID tenantId,
            UUID organizationId,
            UUID actorId,
            String actorRole,
            String entityType,
            String entityId,
            String action,
            String source,
            String reason
    ) {
        Objects.requireNonNull(tenantId, "tenantId is required for tenant audit event");
        AuditEvent event = new AuditEvent(
                UUID.randomUUID(),
                AuditScope.TENANT,
                tenantId,
                organizationId,
                Objects.requireNonNull(actorId, "actorId is required"),
                actorRole,
                entityType,
                entityId,
                action,
                MDC.get("correlationId"),
                source,
                reason,
                null,
                Instant.now()
        );
        return repository.save(event);
    }

    @Transactional
    public AuditEvent recordPlatformEvent(
            UUID targetTenantId,
            UUID targetOrganizationId,
            UUID actorId,
            String actorRole,
            String entityType,
            String entityId,
            String action,
            String source,
            String reason
    ) {
        AuditEvent event = new AuditEvent(
                UUID.randomUUID(),
                AuditScope.PLATFORM,
                targetTenantId,
                targetOrganizationId,
                Objects.requireNonNull(actorId, "actorId is required"),
                actorRole,
                entityType,
                entityId,
                action,
                MDC.get("correlationId"),
                source,
                reason,
                null,
                Instant.now()
        );
        return repository.save(event);
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> findTenantEvents(UUID tenantId) {
        return repository.findByTenantIdOrderByOccurredAtDesc(Objects.requireNonNull(tenantId));
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> findTenantScopedEvents(UUID tenantId) {
        return repository.findByTenantIdAndScopeOrderByOccurredAtDesc(Objects.requireNonNull(tenantId), AuditScope.TENANT);
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> findPlatformEvents() {
        return repository.findByScopeOrderByOccurredAtDesc(AuditScope.PLATFORM);
    }
}
