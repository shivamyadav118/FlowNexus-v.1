package com.flownexus.sharedkernel.security;

import java.util.UUID;

public interface AuthorizationEvaluator {

    void requireAccess(AuthenticatedPrincipal principal, String requiredPermission, ResourceTargetDescriptor target);

    boolean hasAccess(AuthenticatedPrincipal principal, String requiredPermission, ResourceTargetDescriptor target);

    default void requireAccessInTenant(
            UUID expectedTenantId,
            AuthenticatedPrincipal principal,
            String requiredPermission,
            ResourceTargetDescriptor target
    ) {
        requireAccess(principal, requiredPermission, target);
    }

    default boolean hasAccessInTenant(
            UUID expectedTenantId,
            AuthenticatedPrincipal principal,
            String requiredPermission,
            ResourceTargetDescriptor target
    ) {
        return hasAccess(principal, requiredPermission, target);
    }
}
