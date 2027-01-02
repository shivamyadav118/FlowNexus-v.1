package com.flownexus.sharedkernel.operations;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Framework-independent invocation request passed by workflowruntime to OperationBindingPort.
 * Keeps requester/initiator, triggering approver, and workflow engine execution identities distinct.
 */
public record WorkflowOperationInvocationRequest(
        UUID tenantId,
        UUID organizationId,
        UUID workflowDefinitionId,
        UUID workflowVersionId,
        UUID workflowInstanceId,
        UUID workflowPhaseId,
        String workflowNodeId,
        UUID workflowInitiatorId,
        UUID triggeredByActorId,
        int executionSequence,
        String idempotencyKey,
        Map<String, Object> workflowVariables
) {
    public WorkflowOperationInvocationRequest {
        Objects.requireNonNull(tenantId, "tenantId is required");
        Objects.requireNonNull(organizationId, "organizationId is required");
        Objects.requireNonNull(workflowDefinitionId, "workflowDefinitionId is required");
        Objects.requireNonNull(workflowInstanceId, "workflowInstanceId is required");
        Objects.requireNonNull(workflowPhaseId, "workflowPhaseId is required");
        Objects.requireNonNull(workflowNodeId, "workflowNodeId is required");
        Objects.requireNonNull(workflowInitiatorId, "workflowInitiatorId is required");
        if (executionSequence < 1) {
            throw new IllegalArgumentException("executionSequence must be >= 1");
        }
        workflowVariables = workflowVariables == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(workflowVariables));
    }
}
