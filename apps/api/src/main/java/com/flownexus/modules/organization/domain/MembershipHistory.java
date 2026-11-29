package com.flownexus.modules.organization.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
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
        this.id = id;
        this.tenantId = tenantId;
        this.userId = userId;
        this.departmentId = departmentId;
        this.teamId = teamId;
        this.validFrom = validFrom;
        this.changedBy = changedBy;
        this.reason = reason;
    }

    public void close(Instant validTo) {
        this.validTo = validTo;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public UUID getDepartmentId() { return departmentId; }
    public UUID getTeamId() { return teamId; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidTo() { return validTo; }
    public UUID getChangedBy() { return changedBy; }
    public String getReason() { return reason; }
}
