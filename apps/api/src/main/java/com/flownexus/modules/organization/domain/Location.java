package com.flownexus.modules.organization.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "locations")
public class Location {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(nullable = false, length = 64)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "address_line", length = 255)
    private String addressLine;

    @Column(length = 120)
    private String city;

    @Column(name = "state_region", length = 120)
    private String stateRegion;

    @Column(length = 120)
    private String country;

    @Column(length = 64)
    private String timezone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private LocationStatus status = LocationStatus.ACTIVE;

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

    protected Location() {}

    public Location(
            UUID tenantId, UUID organizationId, UUID branchId, String code, String name,
            String description, String addressLine, String city, String stateRegion,
            String country, String timezone
    ) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.branchId = branchId;
        this.code = code;
        this.name = name;
        this.description = description;
        this.addressLine = addressLine;
        this.city = city;
        this.stateRegion = stateRegion;
        this.country = country;
        this.timezone = timezone;
        this.status = LocationStatus.ACTIVE;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void update(
            UUID branchId, boolean updateBranch, String name, String description,
            String addressLine, String city, String stateRegion, String country, String timezone
    ) {
        if (this.status == LocationStatus.ARCHIVED) {
            throw new IllegalStateException("Archived Location cannot be modified.");
        }
        if (updateBranch) {
            this.branchId = branchId;
        }
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
        if (description != null) {
            this.description = description.trim();
        }
        if (addressLine != null) {
            this.addressLine = addressLine.trim();
        }
        if (city != null) {
            this.city = city.trim();
        }
        if (stateRegion != null) {
            this.stateRegion = stateRegion.trim();
        }
        if (country != null) {
            this.country = country.trim();
        }
        if (timezone != null) {
            this.timezone = timezone.trim();
        }
        this.updatedAt = Instant.now();
    }

    public void archive(UUID actorId, String reason) {
        if (this.status == LocationStatus.ARCHIVED) {
            throw new IllegalStateException("Location is already archived.");
        }
        this.status = LocationStatus.ARCHIVED;
        this.archivedAt = Instant.now();
        this.archivedBy = actorId;
        this.archiveReason = reason;
        this.updatedAt = this.archivedAt;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getBranchId() { return branchId; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getAddressLine() { return addressLine; }
    public String getCity() { return city; }
    public String getStateRegion() { return stateRegion; }
    public String getCountry() { return country; }
    public String getTimezone() { return timezone; }
    public LocationStatus getStatus() { return status; }
    public Instant getArchivedAt() { return archivedAt; }
    public UUID getArchivedBy() { return archivedBy; }
    public String getArchiveReason() { return archiveReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
