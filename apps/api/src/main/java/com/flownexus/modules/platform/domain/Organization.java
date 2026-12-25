package com.flownexus.modules.platform.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "organizations")
public class Organization {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, unique = true, updatable = false)
    private UUID tenantId;

    @Column(name = "org_code", nullable = false, unique = true, updatable = false, length = 32)
    private String orgCode;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrganizationStatus status;

    @Column(name = "legal_name", length = 255)
    private String legalName;

    @Column(name = "industry", length = 120)
    private String industry;

    @Column(name = "country", length = 100)
    private String country;

    @Column(name = "timezone", length = 64)
    private String timezone;

    @Column(name = "contact_email", length = 255)
    private String contactEmail;

    @Column(name = "activated_at")
    private Instant activatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Organization() {
    }

    public Organization(UUID id, UUID tenantId, String name, OrganizationStatus status, Instant now) {
        this(id, tenantId, generateOrgCode(), name, status, now);
    }

    public Organization(UUID id, UUID tenantId, String orgCode, String name, OrganizationStatus status, Instant now) {
        this.id = id;
        this.tenantId = tenantId;
        this.orgCode = orgCode;
        this.name = name;
        this.status = status;
        this.activatedAt = (status == OrganizationStatus.ACTIVE) ? now : null;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void applyProfileMetadata(String legalName, String industry, String country,
                                     String timezone, String contactEmail, Instant now) {
        this.legalName = trimOrNull(legalName);
        this.industry = trimOrNull(industry);
        this.country = trimOrNull(country);
        this.timezone = trimOrNull(timezone);
        this.contactEmail = trimOrNull(contactEmail);
        this.updatedAt = now;
    }

    public void updateProfile(String name, String legalName, String industry,
                              String country, String timezone, String contactEmail, Instant now) {
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
        if (legalName != null) {
            this.legalName = trimOrNull(legalName);
        }
        if (industry != null) {
            this.industry = trimOrNull(industry);
        }
        if (country != null) {
            this.country = trimOrNull(country);
        }
        if (timezone != null) {
            this.timezone = trimOrNull(timezone);
        }
        if (contactEmail != null) {
            this.contactEmail = trimOrNull(contactEmail);
        }
        this.updatedAt = now;
    }

    private static String trimOrNull(String val) {
        if (val == null || val.isBlank()) {
            return null;
        }
        return val.trim();
    }

    private static String generateOrgCode() {
        StringBuilder sb = new StringBuilder("ORG-");
        for (int i = 0; i < 8; i++) {
            sb.append(CODE_ALPHABET[RANDOM.nextInt(CODE_ALPHABET.length)]);
        }
        return sb.toString();
    }

    public void regenerateOrgCode() {
        this.orgCode = generateOrgCode();
    }

    public void suspend(Instant now) {
        this.status = OrganizationStatus.SUSPENDED;
        this.updatedAt = now;
    }

    public void activate(Instant now) {
        this.status = OrganizationStatus.ACTIVE;
        if (this.activatedAt == null) {
            this.activatedAt = now;
        }
        this.updatedAt = now;
    }

    public boolean isActive() {
        return this.status == OrganizationStatus.ACTIVE;
    }

    public boolean isPendingActivation() {
        return this.status == OrganizationStatus.PENDING_ACTIVATION;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public String getOrgCode() { return orgCode; }
    public String getName() { return name; }
    public OrganizationStatus getStatus() { return status; }
    public String getLegalName() { return legalName; }
    public String getIndustry() { return industry; }
    public String getCountry() { return country; }
    public String getTimezone() { return timezone; }
    public String getContactEmail() { return contactEmail; }
    public Instant getActivatedAt() { return activatedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
