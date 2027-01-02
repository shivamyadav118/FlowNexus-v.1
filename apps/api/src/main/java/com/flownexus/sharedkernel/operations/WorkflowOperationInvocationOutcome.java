package com.flownexus.sharedkernel.operations;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Framework-independent result of executing a workflow-bound business operation,
 * including mapped workflow outputs and evaluation freshness metadata.
 */
public record WorkflowOperationInvocationOutcome(
        UUID bindingId,
        UUID executionId,
        String operationCode,
        int contractVersion,
        boolean success,
        boolean idempotentReplay,
        String errorCode,
        String errorMessage,
        Map<String, Object> mappedOutputs,
        Instant evaluatedAt
) {
    public WorkflowOperationInvocationOutcome {
        mappedOutputs = mappedOutputs == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(mappedOutputs));
    }
}
