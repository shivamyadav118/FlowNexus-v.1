package com.flownexus.modules.organization.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "departments")
public class Department {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "business_unit_id")
    private UUID businessUnitId;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DepartmentStatus status;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "archived_by")
    private UUID archivedBy;

    @Column(name = "archive_reason", columnDefinition = "TEXT")
    private String archiveReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Department() {
    }

    public Department(UUID id, UUID tenantId, UUID organizationId, String name, Instant now) {
        this.id = id;
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.name = name;
        this.status = DepartmentStatus.ACTIVE;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void rename(String name, Instant now) {
        this.name = name;
        this.updatedAt = now;
    }

    public void updateBusinessUnit(UUID businessUnitId, Instant now) {
        this.businessUnitId = businessUnitId;
        this.updatedAt = now;
    }

    public void archive(Instant now) {
        this.status = DepartmentStatus.ARCHIVED;
        this.archivedAt = now;
        this.updatedAt = now;
    }

    public void archive(UUID actorId, String reason, Instant now) {
        this.status = DepartmentStatus.ARCHIVED;
        this.archivedAt = now;
        this.archivedBy = actorId;
        this.archiveReason = reason;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return this.status == DepartmentStatus.ACTIVE;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getBusinessUnitId() { return businessUnitId; }
    public String getName() { return name; }
    public DepartmentStatus getStatus() { return status; }
    public Instant getArchivedAt() { return archivedAt; }
    public UUID getArchivedBy() { return archivedBy; }
    public String getArchiveReason() { return archiveReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
