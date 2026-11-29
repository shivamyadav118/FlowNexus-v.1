package com.flownexus.modules.platform.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "platform_accounts")
public class PlatformAccount {

    @Id
    private UUID id;

    @Column(name = "normalized_email", nullable = false, unique = true)
    private String normalizedEmail;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(nullable = false)
    private String status;

    @Column(name = "token_version", nullable = false)
    private long tokenVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PlatformAccount() {
    }

    public PlatformAccount(UUID id, String normalizedEmail, String passwordHash, String displayName, String status, Instant createdAt) {
        this.id = id;
        this.normalizedEmail = normalizedEmail;
        this.passwordHash = passwordHash;
        this.displayName = displayName;
        this.status = status;
        this.tokenVersion = 1L;
        this.createdAt = createdAt;
    }

    public boolean isActive() {
        return "ACTIVE".equals(this.status);
    }

    public UUID getId() { return id; }
    public String getNormalizedEmail() { return normalizedEmail; }
    public String getPasswordHash() { return passwordHash; }
    public String getDisplayName() { return displayName; }
    public String getStatus() { return status; }
    public long getTokenVersion() { return tokenVersion; }
    public Instant getCreatedAt() { return createdAt; }
}
