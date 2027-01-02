package com.flownexus.modules.operationregistry.application;

import com.flownexus.sharedkernel.operations.BusinessOperationDescriptor;
import com.flownexus.sharedkernel.security.AuthenticatedPrincipal;
import com.flownexus.sharedkernel.security.ResourceTargetDescriptor;
import com.flownexus.sharedkernel.security.ScopeType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Builds server-side ResourceTargetDescriptor strictly from descriptor supportedScopes and verified tenant principal.
 */
@Component
public class OperationTargetFactory {

    public ResourceTargetDescriptor resolveTarget(AuthenticatedPrincipal actor, BusinessOperationDescriptor desc) {
        if (desc.supportedScopes().contains(ScopeType.ORGANIZATION)) {
            return ResourceTargetDescriptor.forOrganization(actor.tenantId());
        }
        throw new AccessDeniedException(
                "No supported authorization target builder configured for operation " + desc.operationCode());
    }
}
