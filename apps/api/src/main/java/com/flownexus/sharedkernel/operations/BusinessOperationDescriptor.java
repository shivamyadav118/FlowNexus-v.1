package com.flownexus.sharedkernel.operations;

import com.flownexus.sharedkernel.security.ScopeType;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable code-owned descriptor for a registered Business Operation (R1).
 * Compiled into the owning module so neither AI nor runtime SQL edits can introduce arbitrary handlers.
 */
public record BusinessOperationDescriptor(
        String operationCode,
        String moduleOwnership,
        String displayName,
        String description,
        int contractVersion,
        OperationContractSchema inputSchema,
        OperationContractSchema outputSchema,
        Set<ScopeType> supportedScopes,
        String requiredPermission,
        OperationExecutionMode executionMode,
        ApprovalRequirement approvalRequirement,
        IdempotencyPolicy idempotencyPolicy,
        AuditPolicy auditPolicy,
        List<String> declaredErrorCodes,
        String outcomeEventType
) {
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{2,63}$");

    public BusinessOperationDescriptor {
        if (operationCode == null || !CODE_PATTERN.matcher(operationCode).matches()) {
            throw new IllegalArgumentException("Invalid operationCode: " + operationCode);
        }
        if (moduleOwnership == null || moduleOwnership.isBlank()) {
            throw new IllegalArgumentException("moduleOwnership is required for " + operationCode);
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("displayName is required for " + operationCode);
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("description is required for " + operationCode);
        }
        if (contractVersion < 1) {
            throw new IllegalArgumentException("contractVersion must be >= 1 for " + operationCode);
        }
        Objects.requireNonNull(inputSchema, "inputSchema is required for " + operationCode);
        Objects.requireNonNull(outputSchema, "outputSchema is required for " + operationCode);
        if (inputSchema.contractVersion() != contractVersion || outputSchema.contractVersion() != contractVersion) {
            throw new IllegalArgumentException("Input/output schema contractVersion mismatch for " + operationCode);
        }
        if (supportedScopes == null || supportedScopes.isEmpty()) {
            throw new IllegalArgumentException("At least one ScopeType is required for " + operationCode);
        }
        supportedScopes = Set.copyOf(supportedScopes);
        if (requiredPermission == null || requiredPermission.isBlank()) {
            throw new IllegalArgumentException("requiredPermission is required for " + operationCode);
        }
        Objects.requireNonNull(executionMode, "executionMode is required for " + operationCode);
        Objects.requireNonNull(approvalRequirement, "approvalRequirement is required for " + operationCode);
        Objects.requireNonNull(idempotencyPolicy, "idempotencyPolicy is required for " + operationCode);
        Objects.requireNonNull(auditPolicy, "auditPolicy is required for " + operationCode);
        if (executionMode == OperationExecutionMode.APPROVAL_GATED && approvalRequirement == ApprovalRequirement.NONE) {
            throw new IllegalArgumentException("APPROVAL_GATED operation cannot have NONE approvalRequirement: " + operationCode);
        }
        if (executionMode == OperationExecutionMode.READ_ONLY && approvalRequirement == ApprovalRequirement.MANDATORY) {
            throw new IllegalArgumentException("READ_ONLY operation cannot require MANDATORY approval: " + operationCode);
        }
        declaredErrorCodes = declaredErrorCodes == null ? List.of() : List.copyOf(declaredErrorCodes);
    }
}
