package com.flownexus.modules.audit.infrastructure;

import com.flownexus.modules.audit.domain.AuditEvent;
import com.flownexus.modules.audit.domain.AuditScope;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Append-only repository: exposes save and scoped reads only (no delete or update).
 */
public interface AuditEventRepository extends Repository<AuditEvent, UUID> {

    AuditEvent save(AuditEvent event);

    List<AuditEvent> findByTenantIdOrderByOccurredAtDesc(UUID tenantId);

    List<AuditEvent> findByTenantIdAndScopeOrderByOccurredAtDesc(UUID tenantId, AuditScope scope);

    List<AuditEvent> findByScopeOrderByOccurredAtDesc(AuditScope scope);
}
