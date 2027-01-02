package com.flownexus.modules.organization.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "membership_history")
public class MembershipHistory {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "department_id", nullable = false, updatable = false)
    private UUID departmentId;

    @Column(name = "team_id", nullable = false, updatable = false)
    private UUID teamId;

    @Column(name = "business_unit_id", updatable = false)
    private UUID businessUnitId;

    @Column(name = "branch_id", updatable = false)
    private UUID branchId;

    @Column(name = "location_id", updatable = false)
    private UUID locationId;

    @Column(name = "valid_from", nullable = false, updatable = false)
    private Instant validFrom;

    @Column(name = "valid_to")
    private Instant validTo;

    @Column(name = "changed_by", nullable = false, updatable = false)
    private UUID changedBy;

    @Column(updatable = false)
    private String reason;

    protected MembershipHistory() {
    }

    public MembershipHistory(UUID id, UUID tenantId, UUID userId, UUID departmentId, UUID teamId, Instant validFrom, UUID changedBy, String reason) {
        this(id, tenantId, userId, departmentId, teamId, null, null, null, validFrom, changedBy, reason);
    }

    public MembershipHistory(
            UUID id, UUID tenantId, UUID userId, UUID departmentId, UUID teamId,
            UUID businessUnitId, UUID branchId, UUID locationId,
            Instant validFrom, UUID changedBy, String reason
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.userId = userId;
        this.departmentId = departmentId;
        this.teamId = teamId;
        this.businessUnitId = businessUnitId;
        this.branchId = branchId;
        this.locationId = locationId;
        this.validFrom = validFrom.truncatedTo(ChronoUnit.MICROS);
        this.changedBy = changedBy;
        this.reason = reason;
    }

    public static Instant computeEffectiveNow(Instant candidate, Instant previousValidFrom) {
        Instant truncated = (candidate == null ? Instant.now() : candidate).truncatedTo(ChronoUnit.MICROS);
        if (previousValidFrom != null) {
            Instant prevMicros = previousValidFrom.truncatedTo(ChronoUnit.MICROS);
            if (!truncated.isAfter(prevMicros)) {
                return prevMicros.plus(1, ChronoUnit.MICROS);
            }
        }
        return truncated;
    }

    public void close(Instant validTo) {
        this.validTo = validTo == null ? null : validTo.truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getTeamId() { return teamId; }
    public UUID getBusinessUnitId() { return businessUnitId; }
    public UUID getBranchId() { return branchId; }
    public UUID getLocationId() { return locationId; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidTo() { return validTo; }
    public UUID getChangedBy() { return changedBy; }
    public String getReason() { return reason; }
}
