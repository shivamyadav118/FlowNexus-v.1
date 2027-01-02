package com.flownexus.sharedkernel.operations;

import com.flownexus.sharedkernel.security.ScopeType;

import java.util.List;
import java.util.Set;

/**
 * Non-sensitive discovery summary exposed to authorized tenants, employees, and AI Configurator.
 */
public record OperationSummary(
        String operationCode,
        String moduleOwnership,
        String displayName,
        String description,
        int contractVersion,
        OperationExecutionMode executionMode,
        ApprovalRequirement effectiveApprovalRequirement,
        IdempotencyPolicy idempotencyPolicy,
        String requiredPermission,
        Set<ScopeType> supportedScopes,
        OperationContractSchema inputSchema,
        OperationContractSchema outputSchema,
        List<String> declaredErrorCodes
) {
}
