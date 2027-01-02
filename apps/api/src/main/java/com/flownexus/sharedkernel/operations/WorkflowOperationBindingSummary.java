package com.flownexus.sharedkernel.operations;

import java.util.UUID;

/**
 * Framework-independent read view of a declarative workflow-node-to-operation binding.
 */
public record WorkflowOperationBindingSummary(
        UUID id,
        UUID tenantId,
        UUID organizationId,
        UUID workflowDefinitionId,
        String workflowNodeId,
        String operationCode,
        int contractVersion,
        String inputMappingJson,
        String outputMappingJson,
        boolean enabled
) {
}
