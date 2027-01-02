package com.flownexus.modules.operationregistry.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "business_operation_executions")
public class BusinessOperationExecution {

    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "operation_code", nullable = false, length = 64, updatable = false)
    private String operationCode;

    @Column(name = "contract_version", nullable = false, updatable = false)
    private int contractVersion;

    @Column(name = "requester_id", nullable = false, updatable = false)
    private UUID requesterId;

    @Column(name = "approver_id", updatable = false)
    private UUID approverId;

    @Column(name = "system_executor_id", updatable = false)
    private UUID systemExecutorId;

    @Column(name = "idempotency_key", length = 128, updatable = false)
    private String idempotencyKey;

    @Column(name = "payload_sha256", length = 64, updatable = false)
    private String payloadSha256;

    @Column(nullable = false, length = 32, updatable = false)
    private String status;

    @Column(name = "output_json", columnDefinition = "TEXT", updatable = false)
    private String outputJson;

    @Column(name = "error_code", length = 64, updatable = false)
    private String errorCode;

    @Column(name = "error_message", length = 1000, updatable = false)
    private String errorMessage;

    @Column(name = "correlation_id", length = 128, updatable = false)
    private String correlationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at", updatable = false)
    private Instant completedAt;

    protected BusinessOperationExecution() {
    }

    public BusinessOperationExecution(
            UUID tenantId,
            UUID organizationId,
            String operationCode,
            int contractVersion,
            UUID requesterId,
            UUID approverId,
            UUID systemExecutorId,
            String idempotencyKey,
            String payloadSha256,
            String status,
            String outputJson,
            String errorCode,
            String errorMessage,
            String correlationId,
            Instant now
    ) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.organizationId = organizationId;
        this.operationCode = operationCode;
        this.contractVersion = contractVersion;
        this.requesterId = requesterId;
        this.approverId = approverId;
        this.systemExecutorId = systemExecutorId;
        this.idempotencyKey = idempotencyKey;
        this.payloadSha256 = payloadSha256;
        this.status = status;
        this.outputJson = outputJson;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage != null && errorMessage.length() > 1000
                ? errorMessage.substring(0, 1000) : errorMessage;
        this.correlationId = correlationId;
        this.createdAt = now;
        this.completedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOrganizationId() { return organizationId; }
    public String getOperationCode() { return operationCode; }
    public int getContractVersion() { return contractVersion; }
    public UUID getRequesterId() { return requesterId; }
    public UUID getApproverId() { return approverId; }
    public UUID getSystemExecutorId() { return systemExecutorId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getPayloadSha256() { return payloadSha256; }
    public String getStatus() { return status; }
    public String getOutputJson() { return outputJson; }
    public String getErrorCode() { return errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public String getCorrelationId() { return correlationId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCompletedAt() { return completedAt; }
}
