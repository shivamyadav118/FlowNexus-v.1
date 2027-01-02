package com.flownexus.sharedkernel.operations;

import java.util.Objects;
import java.util.UUID;

/**
 * Separates initiator, human approver, and system execution identity cleanly for audit & post-approval safety.
 */
public record OperationExecutionIdentities(
        UUID requesterId,
        UUID approverId,
        UUID systemExecutorId
) {
    public OperationExecutionIdentities {
        Objects.requireNonNull(requesterId, "requesterId is required");
    }

    public static OperationExecutionIdentities directRequest(UUID requesterId) {
        return new OperationExecutionIdentities(requesterId, null, null);
    }

    public static OperationExecutionIdentities postApproval(UUID requesterId, UUID approverId, UUID systemExecutorId) {
        Objects.requireNonNull(approverId, "approverId is required for post-approval execution");
        Objects.requireNonNull(systemExecutorId, "systemExecutorId is required for post-approval execution");
        return new OperationExecutionIdentities(requesterId, approverId, systemExecutorId);
    }
}
