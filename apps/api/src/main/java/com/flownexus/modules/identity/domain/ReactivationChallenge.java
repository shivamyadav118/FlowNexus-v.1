package com.flownexus.modules.identity.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reactivation_challenges")
public class ReactivationChallenge {

    public static final int MAX_ATTEMPTS = 5;

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 128)
    private String tokenHash;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "used_at")
    private Instant usedAt;

    protected ReactivationChallenge() {
    }

    public ReactivationChallenge(UUID id, UUID tenantId, UUID userId, String tokenHash, Instant expiresAt, Instant createdAt) {
        this.id = id;
        this.tenantId = tenantId;
        this.userId = userId;
        this.tokenHash = tokenHash;
        this.status = "PENDING";
        this.attemptCount = 0;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public boolean isPendingAndValid(Instant now) {
        return "PENDING".equals(status) && attemptCount < MAX_ATTEMPTS && now.isBefore(expiresAt);
    }

    public void recordFailedAttempt() {
        this.attemptCount++;
        if (this.attemptCount >= MAX_ATTEMPTS) {
            this.status = "REVOKED";
        }
    }

    public void markUsed(Instant now) {
        this.status = "USED";
        this.usedAt = now;
    }

    public void revoke() {
        if ("PENDING".equals(this.status)) {
            this.status = "REVOKED";
        }
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public String getTokenHash() { return tokenHash; }
    public String getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUsedAt() { return usedAt; }
}
