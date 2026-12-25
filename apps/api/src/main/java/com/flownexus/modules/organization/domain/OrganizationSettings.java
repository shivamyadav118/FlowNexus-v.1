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
@Table(name = "organization_settings")
public class OrganizationSettings {

    @Id
    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, unique = true)
    private UUID organizationId;

    @Column(name = "invitation_expiry_hours", nullable = false)
    private int invitationExpiryHours;

    @Enumerated(EnumType.STRING)
    @Column(name = "core_config_status", nullable = false)
    private CoreConfigurationStatus coreConfigStatus = CoreConfigurationStatus.NOT_STARTED;

    @Column(name = "org_structure_configured", nullable = false)
    private boolean orgStructureConfigured;

    @Column(name = "employee_designation_configured", nullable = false)
    private boolean employeeDesignationConfigured;

    @Column(name = "roles_configured", nullable = false)
    private boolean rolesConfigured;

    @Column(name = "permissions_configured", nullable = false)
    private boolean permissionsConfigured;

    @Column(name = "access_scopes_configured", nullable = false)
    private boolean accessScopesConfigured;

    @Column(name = "core_config_approved_by")
    private UUID coreConfigApprovedBy;

    @Column(name = "core_config_approved_at")
    private Instant coreConfigApprovedAt;

    @Column(name = "core_config_rejection_reason")
    private String coreConfigRejectionReason;

    @Column(name = "designation_enabled", nullable = false)
    private boolean designationEnabled;

    @Column(name = "core_config_version", nullable = false)
    private long coreConfigVersion = 1L;

    @Column(name = "core_config_submitted_version")
    private Long coreConfigSubmittedVersion;

    @Column(name = "core_config_approved_version")
    private Long coreConfigApprovedVersion;

    @Column(name = "core_config_invalidation_reason")
    private String coreConfigInvalidationReason;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OrganizationSettings() {
    }

    public OrganizationSettings(UUID tenantId, UUID organizationId, int invitationExpiryHours, Instant updatedAt) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.invitationExpiryHours = invitationExpiryHours;
        this.coreConfigStatus = CoreConfigurationStatus.NOT_STARTED;
        this.updatedAt = updatedAt;
    }

    public void updateInvitationExpiryHours(int hours, Instant now) {
        if (hours < 1 || hours > 720) {
            throw new IllegalArgumentException("Invitation expiry hours must be between 1 and 720");
        }
        this.invitationExpiryHours = hours;
        this.updatedAt = now;
    }

    public boolean allCoreAreasConfigured() {
        return orgStructureConfigured
                && employeeDesignationConfigured
                && rolesConfigured
                && permissionsConfigured
                && accessScopesConfigured;
    }

    public boolean isInvitationsAllowed() {
        return coreConfigStatus == CoreConfigurationStatus.APPROVED
                || coreConfigStatus == CoreConfigurationStatus.LEGACY_GRANDFATHERED;
    }

    public boolean toggleDesignationEnabled(boolean enabled, Instant now) {
        if (this.designationEnabled == enabled) {
            return false;
        }
        this.designationEnabled = enabled;
        this.updatedAt = now;
        return invalidateOnConfigChange("DESIGNATION_ENABLED_CHANGED", now);
    }

    public void updateCoreChecklist(
            boolean orgStructureConfigured,
            boolean employeeDesignationConfigured,
            boolean rolesConfigured,
            boolean permissionsConfigured,
            boolean accessScopesConfigured,
            Instant now
    ) {
        this.orgStructureConfigured = orgStructureConfigured;
        this.employeeDesignationConfigured = employeeDesignationConfigured;
        this.rolesConfigured = rolesConfigured;
        this.permissionsConfigured = permissionsConfigured;
        this.accessScopesConfigured = accessScopesConfigured;
        this.coreConfigVersion += 1;
        this.coreConfigSubmittedVersion = null;
        this.coreConfigInvalidationReason = null;
        if (this.coreConfigStatus == CoreConfigurationStatus.APPROVED
                || this.coreConfigStatus == CoreConfigurationStatus.PENDING_APPROVAL
                || this.coreConfigStatus == CoreConfigurationStatus.REJECTED) {
            this.coreConfigStatus = CoreConfigurationStatus.NOT_STARTED;
            this.coreConfigApprovedVersion = null;
            this.coreConfigApprovedBy = null;
            this.coreConfigApprovedAt = null;
            this.coreConfigRejectionReason = null;
        }
        this.updatedAt = now;
    }

    public void submitForApproval(Instant now) {
        if (!allCoreAreasConfigured()) {
            throw new IllegalStateException("All 5 core configuration areas must be completed before submitting for approval");
        }
        this.coreConfigStatus = CoreConfigurationStatus.PENDING_APPROVAL;
        this.coreConfigSubmittedVersion = this.coreConfigVersion;
        this.coreConfigRejectionReason = null;
        this.coreConfigInvalidationReason = null;
        this.updatedAt = now;
    }

    public void approveCoreConfiguration(UUID approvedBy, Instant now) {
        if (!allCoreAreasConfigured()) {
            throw new IllegalStateException("All 5 core configuration areas must be completed before approval");
        }
        if (this.coreConfigStatus != CoreConfigurationStatus.PENDING_APPROVAL) {
            throw new IllegalStateException("Core configuration must be submitted for approval before it can be approved");
        }
        if (this.coreConfigSubmittedVersion == null || !this.coreConfigSubmittedVersion.equals(this.coreConfigVersion)) {
            throw new IllegalStateException("Submitted core configuration is stale; please resubmit before approving");
        }
        this.coreConfigStatus = CoreConfigurationStatus.APPROVED;
        this.coreConfigApprovedVersion = this.coreConfigVersion;
        this.coreConfigApprovedBy = approvedBy;
        this.coreConfigApprovedAt = now;
        this.coreConfigRejectionReason = null;
        this.coreConfigInvalidationReason = null;
        this.updatedAt = now;
    }

    public void rejectCoreConfiguration(String reason, Instant now) {
        this.coreConfigStatus = CoreConfigurationStatus.REJECTED;
        this.coreConfigSubmittedVersion = null;
        this.coreConfigApprovedVersion = null;
        this.coreConfigApprovedBy = null;
        this.coreConfigApprovedAt = null;
        this.coreConfigRejectionReason = reason == null || reason.isBlank() ? "Rejected by organization administrator" : reason.trim();
        this.updatedAt = now;
    }

    public boolean invalidateOnConfigChange(String reason, Instant now) {
        this.coreConfigVersion += 1;
        this.coreConfigSubmittedVersion = null;
        this.updatedAt = now;
        if (this.coreConfigStatus == CoreConfigurationStatus.APPROVED
                || this.coreConfigStatus == CoreConfigurationStatus.PENDING_APPROVAL) {
            boolean wasApproved = this.coreConfigStatus == CoreConfigurationStatus.APPROVED;
            this.coreConfigStatus = CoreConfigurationStatus.PENDING_APPROVAL;
            this.coreConfigApprovedVersion = null;
            this.coreConfigApprovedBy = null;
            this.coreConfigApprovedAt = null;
            this.coreConfigInvalidationReason = reason == null || reason.isBlank() ? "CORE_CONFIG_CHANGED" : reason.trim();
            return wasApproved;
        }
        return false;
    }

    public boolean invalidateApprovalIfApproved(Instant now) {
        return invalidateOnConfigChange("CORE_CONFIG_CHANGED", now);
    }

    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public int getInvitationExpiryHours() { return invitationExpiryHours; }
    public CoreConfigurationStatus getCoreConfigStatus() { return coreConfigStatus; }
    public boolean isOrgStructureConfigured() { return orgStructureConfigured; }
    public boolean isEmployeeDesignationConfigured() { return employeeDesignationConfigured; }
    public boolean isRolesConfigured() { return rolesConfigured; }
    public boolean isPermissionsConfigured() { return permissionsConfigured; }
    public boolean isAccessScopesConfigured() { return accessScopesConfigured; }
    public UUID getCoreConfigApprovedBy() { return coreConfigApprovedBy; }
    public Instant getCoreConfigApprovedAt() { return coreConfigApprovedAt; }
    public String getCoreConfigRejectionReason() { return coreConfigRejectionReason; }
    public boolean isDesignationEnabled() { return designationEnabled; }
    public long getCoreConfigVersion() { return coreConfigVersion; }
    public Long getCoreConfigSubmittedVersion() { return coreConfigSubmittedVersion; }
    public Long getCoreConfigApprovedVersion() { return coreConfigApprovedVersion; }
    public String getCoreConfigInvalidationReason() { return coreConfigInvalidationReason; }
    public Instant getUpdatedAt() { return updatedAt; }
}
