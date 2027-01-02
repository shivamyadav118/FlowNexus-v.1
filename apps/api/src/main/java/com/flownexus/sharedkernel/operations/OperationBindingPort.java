package com.flownexus.sharedkernel.operations;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Framework-independent SPI bridging workflowdefinition / workflowruntime with operationregistry.
 * Implementations must validate tenant/org/workflow/node ownership, re-enforce initiator authorization
 * and tenant enablement, enforce READ_ONLY restriction in R5, and delegate execution strictly through
 * OperationExecutionService.
 */
public interface OperationBindingPort {

    Optional<WorkflowOperationBindingSummary> findBinding(
            UUID tenantId,
            UUID workflowDefinitionId,
            String workflowNodeId
    );

    List<String> validateBindingForNode(
            UUID tenantId,
            UUID organizationId,
            UUID workflowDefinitionId,
            String workflowNodeId
    );

    WorkflowOperationInvocationOutcome executeBoundOperation(
            WorkflowOperationInvocationRequest request
    );
}
