package com.flownexus.modules.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "revoked_tokens")
public class RevokedToken {

    @Id
    private String jti;

    @Column(nullable = false)
    private String scope;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at", nullable = false)
    private Instant revokedAt;

    @Column(nullable = false)
    private String reason;

    protected RevokedToken() {
    }

    public RevokedToken(String jti, String scope, UUID tenantId, UUID actorId, Instant expiresAt, Instant revokedAt, String reason) {
        this.jti = jti;
        this.scope = scope;
        this.tenantId = tenantId;
        this.actorId = actorId;
        this.expiresAt = expiresAt;
        this.revokedAt = revokedAt;
        this.reason = reason;
    }

    public String getJti() { return jti; }
    public String getScope() { return scope; }
    public UUID getTenantId() { return tenantId; }
    public UUID getActorId() { return actorId; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getReason() { return reason; }
}
