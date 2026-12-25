package com.flownexus.modules.organization.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "designations")
public class Designation {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]{1,63}$");

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "code", nullable = false, updatable = false, length = 64)
    private String code;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "level_order", nullable = false)
    private int levelOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private DesignationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Designation() {
    }

    public Designation(
            UUID id,
            UUID tenantId,
            String code,
            String name,
            String description,
            int levelOrder,
            Instant now
    ) {
        String normalizedCode = normalizeCode(code);
        if (!CODE_PATTERN.matcher(normalizedCode).matches()) {
            throw new IllegalArgumentException("Designation code must match ^[A-Z0-9][A-Z0-9_-]{1,63}$");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Designation name is required");
        }
        if (levelOrder < 0) {
            throw new IllegalArgumentException("Designation levelOrder must be >= 0");
        }
        Instant ts = (now == null ? Instant.now() : now).truncatedTo(ChronoUnit.MICROS);
        this.id = id;
        this.tenantId = tenantId;
        this.code = normalizedCode;
        this.name = name.trim();
        this.description = description == null ? null : description.trim();
        this.levelOrder = levelOrder;
        this.status = DesignationStatus.ACTIVE;
        this.createdAt = ts;
        this.updatedAt = ts;
    }

    public static String normalizeCode(String rawCode) {
        return rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
    }

    public boolean isActive() {
        return this.status == DesignationStatus.ACTIVE;
    }

    public void updateDetails(String name, String description, int levelOrder, Instant now) {
        if (!isActive()) {
            throw new IllegalStateException("Archived designation cannot be updated");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Designation name is required");
        }
        if (levelOrder < 0) {
            throw new IllegalArgumentException("Designation levelOrder must be >= 0");
        }
        this.name = name.trim();
        this.description = description == null ? null : description.trim();
        this.levelOrder = levelOrder;
        this.updatedAt = (now == null ? Instant.now() : now).truncatedTo(ChronoUnit.MICROS);
    }

    public void archive(Instant now) {
        if (!isActive()) {
            throw new IllegalStateException("Designation is already archived");
        }
        this.status = DesignationStatus.ARCHIVED;
        this.updatedAt = (now == null ? Instant.now() : now).truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public int getLevelOrder() { return levelOrder; }
    public DesignationStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
