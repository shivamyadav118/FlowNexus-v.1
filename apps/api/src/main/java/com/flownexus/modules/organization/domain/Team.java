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
@Table(name = "teams")
public class Team {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "department_id", nullable = false, updatable = false)
    private UUID departmentId;

    @Column(name = "location_id")
    private UUID locationId;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TeamStatus status;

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

    protected Team() {
    }

    public Team(UUID id, UUID tenantId, UUID departmentId, String name, Instant now) {
        this.id = id;
        this.tenantId = tenantId;
        this.departmentId = departmentId;
        this.name = name;
        this.status = TeamStatus.ACTIVE;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void rename(String name, Instant now) {
        this.name = name;
        this.updatedAt = now;
    }

    public void updateLocation(UUID locationId, Instant now) {
        this.locationId = locationId;
        this.updatedAt = now;
    }

    public void archive(Instant now) {
        this.status = TeamStatus.ARCHIVED;
        this.archivedAt = now;
        this.updatedAt = now;
    }

    public void archive(UUID actorId, String reason, Instant now) {
        this.status = TeamStatus.ARCHIVED;
        this.archivedAt = now;
        this.archivedBy = actorId;
        this.archiveReason = reason;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return this.status == TeamStatus.ACTIVE;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getLocationId() { return locationId; }
    public String getName() { return name; }
    public TeamStatus getStatus() { return status; }
    public Instant getArchivedAt() { return archivedAt; }
    public UUID getArchivedBy() { return archivedBy; }
    public String getArchiveReason() { return archiveReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
