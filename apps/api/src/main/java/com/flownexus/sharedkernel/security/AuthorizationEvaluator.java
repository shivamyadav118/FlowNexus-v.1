package com.flownexus.sharedkernel.security;

public interface AuthorizationEvaluator {

    void requireAccess(AuthenticatedPrincipal principal, String requiredPermission, ResourceTargetDescriptor target);

    boolean hasAccess(AuthenticatedPrincipal principal, String requiredPermission, ResourceTargetDescriptor target);
}
