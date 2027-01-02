package com.flownexus.modules.organization.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "business_units")
public class BusinessUnit {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(nullable = false, length = 64)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private BusinessUnitStatus status = BusinessUnitStatus.ACTIVE;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "archived_by")
    private UUID archivedBy;

    @Column(name = "archive_reason", columnDefinition = "TEXT")
    private String archiveReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected BusinessUnit() {}

    public BusinessUnit(UUID tenantId, UUID organizationId, String code, String name, String description) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.code = code;
        this.name = name;
        this.description = description;
        this.status = BusinessUnitStatus.ACTIVE;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void update(String name, String description) {
        if (this.status == BusinessUnitStatus.ARCHIVED) {
            throw new IllegalStateException("Archived Business Unit cannot be modified.");
        }
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
        if (description != null) {
            this.description = description.trim();
        }
        this.updatedAt = Instant.now();
    }

    public void archive(UUID actorId, String reason) {
        if (this.status == BusinessUnitStatus.ARCHIVED) {
            throw new IllegalStateException("Business Unit is already archived.");
        }
        this.status = BusinessUnitStatus.ARCHIVED;
        this.archivedAt = Instant.now();
        this.archivedBy = actorId;
        this.archiveReason = reason;
        this.updatedAt = this.archivedAt;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public BusinessUnitStatus getStatus() { return status; }
    public Instant getArchivedAt() { return archivedAt; }
    public UUID getArchivedBy() { return archivedBy; }
    public String getArchiveReason() { return archiveReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
