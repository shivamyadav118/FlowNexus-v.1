package com.flownexus.sharedkernel.operations;

import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Verified server-side execution context passed to a registered BusinessOperationHandler.
 */
public record OperationExecutionContext(
        UUID tenantId,
        UUID organizationId,
        OperationExecutionIdentities identities,
        AuthenticatedPrincipal principal,
        String operationCode,
        int contractVersion,
        ResourceTargetDescriptor target,
        Map<String, Object> input,
        Map<String, Object> tenantConfig,
        String idempotencyKey,
        String correlationId
) {
    public OperationExecutionContext {
        Objects.requireNonNull(tenantId, "tenantId is required");
        Objects.requireNonNull(organizationId, "organizationId is required");
        Objects.requireNonNull(identities, "identities is required");
        Objects.requireNonNull(principal, "principal is required");
        Objects.requireNonNull(operationCode, "operationCode is required");
        Objects.requireNonNull(target, "target is required");
        input = input == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(input));
        tenantConfig = tenantConfig == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(tenantConfig));
    }
}
