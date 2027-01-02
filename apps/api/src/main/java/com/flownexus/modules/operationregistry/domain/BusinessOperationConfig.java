package com.flownexus.modules.operationregistry.domain;

import com.flownexus.sharedkernel.operations.ApprovalRequirement;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "business_operation_configs")
public class BusinessOperationConfig {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "operation_code", nullable = false, length = 64, updatable = false)
    private String operationCode;

    @Column(nullable = false)
    private boolean enabled = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_override", length = 24)
    private ApprovalRequirement approvalOverride;

    @Column(name = "pinned_contract_version")
    private Integer pinnedContractVersion;

    @Column(name = "config_json", columnDefinition = "TEXT")
    private String configJson;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BusinessOperationConfig() {
    }

    public BusinessOperationConfig(UUID tenantId, UUID organizationId, String operationCode, Instant now) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.operationCode = operationCode;
        this.enabled = false;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void applyUpdate(
            boolean enabled,
            ApprovalRequirement baselineRequirement,
            ApprovalRequirement requestedOverride,
            Integer pinnedContractVersion,
            int latestContractVersion,
            String configJson,
            UUID updatedBy,
            Instant now
    ) {
        validateApprovalTighteningOnly(baselineRequirement, requestedOverride);
        if (pinnedContractVersion != null && (pinnedContractVersion < 1 || pinnedContractVersion > latestContractVersion)) {
            throw new IllegalArgumentException("pinnedContractVersion must be between 1 and " + latestContractVersion);
        }
        this.enabled = enabled;
        this.approvalOverride = requestedOverride;
        this.pinnedContractVersion = pinnedContractVersion;
        this.configJson = configJson;
        this.updatedBy = updatedBy;
        this.updatedAt = now;
    }

    public ApprovalRequirement effectiveApprovalRequirement(ApprovalRequirement baseline) {
        if (approvalOverride == null) {
            return baseline;
        }
        return approvalOverride.ordinal() > baseline.ordinal() ? approvalOverride : baseline;
    }

    private static void validateApprovalTighteningOnly(
            ApprovalRequirement baseline, ApprovalRequirement override) {
        if (override == null) {
            return;
        }
        if (override.ordinal() < baseline.ordinal()) {
            throw new IllegalArgumentException(
                    "Approval override " + override + " cannot weaken baseline policy " + baseline);
        }
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getOperationCode() { return operationCode; }
    public boolean isEnabled() { return enabled; }
    public ApprovalRequirement getApprovalOverride() { return approvalOverride; }
    public Integer getPinnedContractVersion() { return pinnedContractVersion; }
    public String getConfigJson() { return configJson; }
    public UUID getUpdatedBy() { return updatedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
