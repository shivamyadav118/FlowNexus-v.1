package com.flownexus.modules.manufacturing.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "mfg_order_sagas")
public class MfgOrderSaga {
    @Id
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "sales_order_id", nullable = false)
    private UUID salesOrderId;

    @Column(name = "correlation_id", nullable = false, length = 128)
    private String correlationId;

    @Column(name = "workflow_instance_id")
    private UUID workflowInstanceId;

    @Column(nullable = false, length = 48)
    private String state;

    @Column(name = "rework_count", nullable = false)
    private int reworkCount = 0;

    @Column(name = "max_rework", nullable = false)
    private int maxRework = 3;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MfgOrderSaga() {}

    public MfgOrderSaga(UUID tenantId, UUID salesOrderId, String correlationId, String initialState) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.salesOrderId = salesOrderId;
        this.correlationId = correlationId;
        this.state = initialState;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void transitionTo(String newState) {
        this.state = newState;
        this.updatedAt = Instant.now();
    }

    public void attachWorkflowInstance(UUID workflowInstanceId) {
        this.workflowInstanceId = workflowInstanceId;
        this.updatedAt = Instant.now();
    }

    public int incrementReworkCount() {
        this.reworkCount += 1;
        this.updatedAt = Instant.now();
        return this.reworkCount;
    }

    public void markCompensationFailed(String error) {
        this.state = "COMPENSATION_FAILED";
        this.lastError = error;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getSalesOrderId() { return salesOrderId; }
    public String getCorrelationId() { return correlationId; }
    public UUID getWorkflowInstanceId() { return workflowInstanceId; }
    public String getState() { return state; }
    public int getReworkCount() { return reworkCount; }
    public int getMaxRework() { return maxRework; }
    public String getLastError() { return lastError; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
