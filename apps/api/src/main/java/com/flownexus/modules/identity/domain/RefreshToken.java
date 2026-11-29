package com.flownexus.modules.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    private UUID id;

    @Column(name = "token_hash", nullable = false, unique = true, length = 128)
    private String tokenHash;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(nullable = false, length = 32)
    private String scope;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "actor_id", nullable = false)
    private UUID actorId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revoked_reason", length = 128)
    private String revokedReason;

    @Column(name = "replaced_by_token_id")
    private UUID replacedByTokenId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected RefreshToken() {
    }

    public RefreshToken(
            UUID id,
            String tokenHash,
            UUID familyId,
            String scope,
            UUID tenantId,
            UUID actorId,
            Instant expiresAt,
            Instant createdAt
    ) {
        this.id = id;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.scope = scope;
        this.tenantId = tenantId;
        this.actorId = actorId;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public boolean isActiveAt(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }

    public void revoke(Instant now, String reason, UUID replacedByTokenId) {
        this.revokedAt = now;
        this.revokedReason = reason;
        this.replacedByTokenId = replacedByTokenId;
    }

    public UUID getId() { return id; }
    public String getTokenHash() { return tokenHash; }
    public UUID getFamilyId() { return familyId; }
    public String getScope() { return scope; }
    public UUID getTenantId() { return tenantId; }
    public UUID getActorId() { return actorId; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getRevokedReason() { return revokedReason; }
    public UUID getReplacedByTokenId() { return replacedByTokenId; }
    public Instant getCreatedAt() { return createdAt; }
}
