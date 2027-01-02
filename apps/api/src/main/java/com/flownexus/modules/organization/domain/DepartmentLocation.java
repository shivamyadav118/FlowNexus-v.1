package com.flownexus.modules.organization.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "department_locations",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_dept_loc_tenant",
                columnNames = {"tenant_id", "department_id", "location_id"}
        )
)
public class DepartmentLocation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "department_id", nullable = false, updatable = false)
    private UUID departmentId;

    @Column(name = "location_id", nullable = false, updatable = false)
    private UUID locationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "created_by")
    private UUID createdBy;

    protected DepartmentLocation() {}

    public DepartmentLocation(UUID tenantId, UUID departmentId, UUID locationId, UUID createdBy) {
        this.tenantId = tenantId;
        this.departmentId = departmentId;
        this.locationId = locationId;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getLocationId() { return locationId; }
    public Instant getCreatedAt() { return createdAt; }
    public UUID getCreatedBy() { return createdBy; }
}
