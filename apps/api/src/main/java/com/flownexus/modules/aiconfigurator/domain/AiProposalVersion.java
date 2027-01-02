package com.flownexus.modules.aiconfigurator.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_proposal_versions")
public class AiProposalVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "proposal_id", nullable = false, updatable = false)
    private UUID proposalId;

    @Column(name = "version_number", nullable = false, updatable = false)
    private int versionNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ProposalStatus status = ProposalStatus.PENDING_REVIEW;

    @Column(name = "proposal_json", nullable = false, columnDefinition = "TEXT")
    private String proposalJson;

    @Column(name = "validation_report_json", columnDefinition = "TEXT")
    private String validationReportJson;

    @Column(name = "schema_version", nullable = false, length = 16)
    private String schemaVersion = "1.0";

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "validated_at")
    private Instant validatedAt;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "rejected_by")
    private UUID rejectedBy;

    @Column(name = "rejected_at")
    private Instant rejectedAt;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected AiProposalVersion() {}

    public AiProposalVersion(
            UUID tenantId, UUID proposalId, int versionNumber,
            String proposalJson, String validationReportJson, UUID createdBy
    ) {
        this.tenantId = tenantId;
        this.proposalId = proposalId;
        this.versionNumber = versionNumber;
        this.proposalJson = proposalJson;
        this.validationReportJson = validationReportJson;
        this.createdBy = createdBy;
        this.status = ProposalStatus.PENDING_REVIEW;
        this.createdAt = Instant.now();
    }

    public void markSuperseded() {
        if (this.status == ProposalStatus.PUBLISHED || this.status == ProposalStatus.APPLIED) {
            throw new IllegalStateException("Applied/published proposal version cannot be superseded.");
        }
        this.status = ProposalStatus.SUPERSEDED;
    }

    public void markValidated(String validationReportJson, boolean valid) {
        this.validationReportJson = validationReportJson;
        this.validatedAt = Instant.now();
        if (valid && (this.status == ProposalStatus.DRAFT
                || this.status == ProposalStatus.AI_GENERATED
                || this.status == ProposalStatus.PENDING_REVIEW)) {
            this.status = ProposalStatus.VALIDATED;
        } else if (!valid && this.status != ProposalStatus.PUBLISHED && this.status != ProposalStatus.APPLIED) {
            this.status = ProposalStatus.FAILED;
        }
    }

    public void submitForApproval() {
        if (this.status != ProposalStatus.VALIDATED && this.status != ProposalStatus.PENDING_REVIEW) {
            throw new IllegalStateException("Only VALIDATED proposal versions can be submitted for approval.");
        }
        this.status = ProposalStatus.PENDING_APPROVAL;
    }

    public void approve(UUID actorId) {
        if (this.status != ProposalStatus.PENDING_REVIEW
                && this.status != ProposalStatus.VALIDATED
                && this.status != ProposalStatus.PENDING_APPROVAL
                && this.status != ProposalStatus.AI_GENERATED) {
            throw new IllegalStateException("Proposal version cannot be approved in status " + this.status);
        }
        this.status = ProposalStatus.APPROVED;
        this.approvedBy = actorId;
        this.approvedAt = Instant.now();
    }

    public void reject(UUID actorId, String reason) {
        if (this.status != ProposalStatus.PENDING_REVIEW
                && this.status != ProposalStatus.VALIDATED
                && this.status != ProposalStatus.PENDING_APPROVAL
                && this.status != ProposalStatus.AI_GENERATED
                && this.status != ProposalStatus.APPROVED) {
            throw new IllegalStateException("Proposal version cannot be rejected in status " + this.status);
        }
        this.status = ProposalStatus.REJECTED;
        this.rejectedBy = actorId;
        this.rejectedAt = Instant.now();
        this.rejectionReason = reason;
    }

    public void markPublished(UUID actorId, String idempotencyKey) {
        if (this.status != ProposalStatus.APPROVED) {
            throw new IllegalStateException("Only APPROVED proposal versions can be published (CONF-01 / AI-WF-DEC-01).");
        }
        this.status = ProposalStatus.PUBLISHED;
        this.publishedBy = actorId;
        this.publishedAt = Instant.now();
        this.idempotencyKey = idempotencyKey;
    }

    public void markApplied(UUID actorId, String idempotencyKey) {
        if (this.status != ProposalStatus.APPROVED) {
            throw new IllegalStateException("Only APPROVED proposal versions can be applied (CONF-01 / AI-WF-DEC-01).");
        }
        this.status = ProposalStatus.APPLIED;
        this.publishedBy = actorId;
        this.publishedAt = Instant.now();
        this.idempotencyKey = idempotencyKey;
    }

    public void markFailed(String reason) {
        this.status = ProposalStatus.FAILED;
        this.failureReason = reason;
    }

    public String getSchemaVersion() { return schemaVersion; }
    public String getFailureReason() { return failureReason; }
    public Instant getValidatedAt()  { return validatedAt; }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getProposalId() { return proposalId; }
    public int getVersionNumber() { return versionNumber; }
    public ProposalStatus getStatus() { return status; }
    public String getProposalJson() { return proposalJson; }
    public String getValidationReportJson() { return validationReportJson; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public UUID getCreatedBy() { return createdBy; }
    public UUID getApprovedBy() { return approvedBy; }
    public Instant getApprovedAt() { return approvedAt; }
    public UUID getRejectedBy() { return rejectedBy; }
    public Instant getRejectedAt() { return rejectedAt; }
    public String getRejectionReason() { return rejectionReason; }
    public UUID getPublishedBy() { return publishedBy; }
    public Instant getPublishedAt() { return publishedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
