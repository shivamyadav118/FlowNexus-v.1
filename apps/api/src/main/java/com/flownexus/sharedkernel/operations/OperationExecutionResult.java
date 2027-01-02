package com.flownexus.sharedkernel.operations;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Framework-independent operation outcome returned by BusinessOperationHandler implementations.
 */
public record OperationExecutionResult(
        boolean success,
        String errorCode,
        String errorMessage,
        Map<String, Object> output
) {
    public OperationExecutionResult {
        output = output == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(output));
    }

    public static OperationExecutionResult ok(Map<String, Object> output) {
        return new OperationExecutionResult(true, null, null, output);
    }

    public static OperationExecutionResult failure(String errorCode, String errorMessage) {
        return new OperationExecutionResult(false, errorCode, errorMessage, Map.of());
    }
}
