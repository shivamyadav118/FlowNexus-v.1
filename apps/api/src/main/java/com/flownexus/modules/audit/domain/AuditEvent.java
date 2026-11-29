package com.flownexus.modules.audit.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Append-only audit event record. Exposes no mutators or delete operations.
 */
@Entity
@Table(name = "audit_events")
public class AuditEvent {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private AuditScope scope;

    @Column(name = "tenant_id", updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    @Column(name = "actor_id", nullable = false, updatable = false)
    private UUID actorId;

    @Column(name = "actor_role", nullable = false, updatable = false)
    private String actorRole;

    @Column(name = "entity_type", nullable = false, updatable = false)
    private String entityType;

    @Column(name = "entity_id", nullable = false, updatable = false)
    private String entityId;

    @Column(nullable = false, updatable = false)
    private String action;

    @Column(name = "correlation_id", updatable = false)
    private String correlationId;

    @Column(nullable = false, updatable = false)
    private String source;

    @Column(updatable = false)
    private String reason;

    @Column(name = "metadata_json", updatable = false)
    private String metadataJson;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected AuditEvent() {
    }

    public AuditEvent(
            UUID id,
            AuditScope scope,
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
            String metadataJson,
            Instant occurredAt
    ) {
        this.id = id;
        this.scope = scope;
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.actorId = actorId;
        this.actorRole = actorRole;
        this.entityType = entityType;
        this.entityId = entityId;
        this.action = action;
        this.correlationId = correlationId;
        this.source = source;
        this.reason = reason;
        this.metadataJson = metadataJson;
        this.occurredAt = occurredAt;
    }

    public UUID getId() { return id; }
    public AuditScope getScope() { return scope; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getActorId() { return actorId; }
    public String getActorRole() { return actorRole; }
    public String getEntityType() { return entityType; }
    public String getEntityId() { return entityId; }
    public String getAction() { return action; }
    public String getCorrelationId() { return correlationId; }
    public String getSource() { return source; }
    public String getReason() { return reason; }
    public String getMetadataJson() { return metadataJson; }
    public Instant getOccurredAt() { return occurredAt; }
}
