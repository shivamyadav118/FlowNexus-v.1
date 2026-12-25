package com.flownexus.modules.workflowdefinition.infrastructure;

import com.flownexus.sharedkernel.security.ResourceAuthorizationPort;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class WorkflowDefinitionResourceAuthorizationPort implements ResourceAuthorizationPort {

    private final WorkflowDefinitionRepository definitionRepo;

    public WorkflowDefinitionResourceAuthorizationPort(WorkflowDefinitionRepository definitionRepo) {
        this.definitionRepo = definitionRepo;
    }

    @Override
    public String supportedResourceType() {
        return "WORKFLOW_DEFINITION";
    }

    @Override
    public boolean existsInTenant(UUID tenantId, UUID resourceId) {
        return definitionRepo.findByIdAndTenantId(resourceId, tenantId).isPresent();
    }
}
