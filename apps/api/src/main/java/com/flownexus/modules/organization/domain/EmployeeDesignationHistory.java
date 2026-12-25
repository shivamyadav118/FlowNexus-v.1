package com.flownexus.modules.organization.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "employee_designation_history")
public class EmployeeDesignationHistory {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "designation_id", updatable = false)
    private UUID designationId;

    @Column(name = "valid_from", nullable = false, updatable = false)
    private Instant validFrom;

    @Column(name = "valid_to")
    private Instant validTo;

    @Column(name = "changed_by", nullable = false, updatable = false)
    private UUID changedBy;

    @Column(name = "reason", length = 500)
    private String reason;

    protected EmployeeDesignationHistory() {
    }

    public EmployeeDesignationHistory(
            UUID id,
            UUID tenantId,
            UUID userId,
            UUID designationId,
            Instant validFrom,
            UUID changedBy,
            String reason
    ) {
        this.id = id;
        this.tenantId = tenantId;
        this.userId = userId;
        this.designationId = designationId;
        this.validFrom = (validFrom == null ? Instant.now() : validFrom).truncatedTo(ChronoUnit.MICROS);
        this.validTo = null;
        this.changedBy = changedBy;
        this.reason = reason;
    }

    public static Instant computeEffectiveNow(Instant candidateNow, Instant previousValidFrom) {
        Instant truncated = (candidateNow == null ? Instant.now() : candidateNow).truncatedTo(ChronoUnit.MICROS);
        if (previousValidFrom == null) {
            return truncated;
        }
        Instant minNext = previousValidFrom.truncatedTo(ChronoUnit.MICROS).plusNanos(1_000L);
        return truncated.isAfter(minNext) ? truncated : minNext;
    }

    public void close(Instant effectiveNow) {
        if (this.validTo != null) {
            throw new IllegalStateException("Designation history interval is already closed");
        }
        Instant truncated = (effectiveNow == null ? Instant.now() : effectiveNow).truncatedTo(ChronoUnit.MICROS);
        if (!truncated.isAfter(this.validFrom)) {
            throw new IllegalArgumentException("validTo must be strictly after validFrom");
        }
        this.validTo = truncated;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public UUID getDesignationId() { return designationId; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidTo() { return validTo; }
    public UUID getChangedBy() { return changedBy; }
    public String getReason() { return reason; }
}
