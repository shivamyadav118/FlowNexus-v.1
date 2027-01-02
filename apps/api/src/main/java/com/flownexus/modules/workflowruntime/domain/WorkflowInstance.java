package com.flownexus.modules.workflowruntime.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workflow_instances")
public class WorkflowInstance {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "workflow_definition_id", nullable = false)
    private UUID workflowDefinitionId;

    @Column(name = "workflow_version_id")
    private UUID workflowVersionId;

    @Column(name = "requester_id", nullable = false)
    private UUID requesterId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InstanceStatus status = InstanceStatus.DRAFT;

    @Column(name = "current_phase_id")
    private UUID currentPhaseId;

    @Column(name = "form_data_json", columnDefinition = "TEXT")
    private String formDataJson;

    @Column(name = "execution_variables_json", columnDefinition = "TEXT")
    private String executionVariablesJson;

    @Column(name = "operation_evaluations_json", columnDefinition = "TEXT")
    private String operationEvaluationsJson;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "rejection_reason_code")
    private String rejectionReasonCode;

    @Column(name = "rejection_explanation", columnDefinition = "TEXT")
    private String rejectionExplanation;

    @Column(name = "cancellation_category")
    private String cancellationCategory;

    @Column(name = "cancellation_explanation", columnDefinition = "TEXT")
    private String cancellationExplanation;

    @Column(name = "sent_back_fields_json", columnDefinition = "TEXT")
    private String sentBackFieldsJson;

    @Column(name = "sla_started_at")
    private Instant slaStartedAt;

    @Column(name = "paused_during_suspension", nullable = false)
    private boolean pausedDuringSuspension = false;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Column(name = "linked_previous_instance_id")
    private UUID linkedPreviousInstanceId;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected WorkflowInstance() {}

    public WorkflowInstance(UUID tenantId, UUID organizationId, UUID workflowDefinitionId,
                            UUID requesterId, String formDataJson) {
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.workflowDefinitionId = workflowDefinitionId;
        this.requesterId = requesterId;
        this.formDataJson = formDataJson;
        this.status = InstanceStatus.DRAFT;
    }

    public void updateDraft(String formDataJson) {
        if (this.status != InstanceStatus.DRAFT) {
            throw new IllegalStateException("Form data is locked; only DRAFT instances can be edited directly.");
        }
        this.formDataJson = formDataJson;
        this.updatedAt = Instant.now();
    }

    public void submit(UUID pinnedVersionId, UUID firstPhaseId, String idempotencyKey) {
        if (this.status != InstanceStatus.DRAFT) {
            throw new IllegalStateException("Only DRAFT instances can be submitted.");
        }
        Instant now = Instant.now();
        this.workflowVersionId = pinnedVersionId;
        this.currentPhaseId = firstPhaseId;
        this.idempotencyKey = idempotencyKey;
        this.status = InstanceStatus.IN_PROGRESS;
        this.submittedAt = now;
        this.slaStartedAt = now;
        this.updatedAt = now;
    }

    public void advanceToPhase(UUID nextPhaseId) {
        if (this.status != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Cannot advance an instance that is not IN_PROGRESS.");
        }
        this.currentPhaseId = nextPhaseId;
        this.updatedAt = Instant.now();
    }

    public void complete() {
        if (this.status != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Cannot complete an instance that is not IN_PROGRESS.");
        }
        Instant now = Instant.now();
        this.status = InstanceStatus.COMPLETED;
        this.currentPhaseId = null;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void reject(String reasonCode, String explanation) {
        if (this.status != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Only IN_PROGRESS instances can be rejected.");
        }
        boolean hasReason = reasonCode != null && !reasonCode.isBlank();
        boolean hasExplanation = explanation != null && !explanation.isBlank();
        if (!hasReason && !hasExplanation) {
            throw new IllegalArgumentException("Rejection requires a reason code or an explanation.");
        }
        Instant now = Instant.now();
        this.status = InstanceStatus.REJECTED;
        this.rejectionReasonCode = hasReason ? reasonCode.trim() : null;
        this.rejectionExplanation = hasExplanation ? explanation.trim() : null;
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void sendBack(String sentBackFieldsJson) {
        if (this.status != InstanceStatus.IN_PROGRESS) {
            throw new IllegalStateException("Only IN_PROGRESS instances can be sent back.");
        }
        this.status = InstanceStatus.SENT_BACK;
        this.sentBackFieldsJson = sentBackFieldsJson;
        // SLA clock (slaStartedAt) intentionally continues during SENT_BACK per HLD §6.6 / §6.8
        this.updatedAt = Instant.now();
    }

    public void resubmit(String updatedFormDataJson) {
        if (this.status != InstanceStatus.SENT_BACK) {
            throw new IllegalStateException("Only SENT_BACK instances can be resubmitted.");
        }
        if (updatedFormDataJson != null) {
            this.formDataJson = updatedFormDataJson;
        }
        this.status = InstanceStatus.IN_PROGRESS;
        this.sentBackFieldsJson = null;
        this.updatedAt = Instant.now();
    }

    public void cancel(String category, String explanation) {
        if (this.status != InstanceStatus.IN_PROGRESS && this.status != InstanceStatus.SENT_BACK && this.status != InstanceStatus.DRAFT) {
            throw new IllegalStateException("Cannot cancel an instance in status: " + this.status);
        }
        if (category == null || category.isBlank() || explanation == null || explanation.isBlank()) {
            throw new IllegalArgumentException("Cancellation requires both a category and an explanation.");
        }
        Instant now = Instant.now();
        this.status = InstanceStatus.CANCELLED;
        this.cancellationCategory = category.trim();
        this.cancellationExplanation = explanation.trim();
        this.completedAt = now;
        this.updatedAt = now;
    }

    public void pauseForSuspension(Instant now) {
        if (this.status == InstanceStatus.IN_PROGRESS || this.status == InstanceStatus.SENT_BACK) {
            this.pausedDuringSuspension = true;
            this.suspendedAt = now;
            this.updatedAt = now;
        }
    }

    public void resumeAfterSuspension(Instant now) {
        this.pausedDuringSuspension = false;
        this.suspendedAt = null;
        this.updatedAt = now;
    }

    public void setLinkedPreviousInstanceId(UUID previousInstanceId) {
        this.linkedPreviousInstanceId = previousInstanceId;
    }

    public void updateExecutionVariables(String executionVariablesJson, String operationEvaluationsJson) {
        this.executionVariablesJson = executionVariablesJson;
        this.operationEvaluationsJson = operationEvaluationsJson;
        this.updatedAt = Instant.now();
    }

    public UUID getId()                         { return id; }
    public UUID getTenantId()                   { return tenantId; }
    public UUID getOrganizationId()             { return organizationId; }
    public UUID getWorkflowDefinitionId()       { return workflowDefinitionId; }
    public UUID getWorkflowVersionId()          { return workflowVersionId; }
    public UUID getRequesterId()                { return requesterId; }
    public InstanceStatus getStatus()           { return status; }
    public UUID getCurrentPhaseId()             { return currentPhaseId; }
    public String getFormDataJson()             { return formDataJson; }
    public String getExecutionVariablesJson()   { return executionVariablesJson; }
    public String getOperationEvaluationsJson() { return operationEvaluationsJson; }
    public String getIdempotencyKey()           { return idempotencyKey; }
    public String getRejectionReasonCode()      { return rejectionReasonCode; }
    public String getRejectionExplanation()     { return rejectionExplanation; }
    public String getCancellationCategory()     { return cancellationCategory; }
    public String getCancellationExplanation()  { return cancellationExplanation; }
    public String getSentBackFieldsJson()       { return sentBackFieldsJson; }
    public Instant getSlaStartedAt()            { return slaStartedAt; }
    public boolean isPausedDuringSuspension()   { return pausedDuringSuspension; }
    public Instant getSuspendedAt()             { return suspendedAt; }
    public UUID getLinkedPreviousInstanceId()   { return linkedPreviousInstanceId; }
    public Instant getSubmittedAt()             { return submittedAt; }
    public Instant getCompletedAt()             { return completedAt; }
    public Instant getCreatedAt()               { return createdAt; }
    public Instant getUpdatedAt()               { return updatedAt; }
}
