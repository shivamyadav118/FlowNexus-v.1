package com.flownexus.modules.workflowdefinition.application;

import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.modules.workflowdefinition.infrastructure.WorkflowDefinitionRepository;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Lightweight read-only lookup for workflow definitions without pulling in authoring/validation dependencies.
 */
@Service
@Transactional(readOnly = true)
public class WorkflowDefinitionLookupService {

    private final WorkflowDefinitionRepository definitionRepo;

    public WorkflowDefinitionLookupService(WorkflowDefinitionRepository definitionRepo) {
        this.definitionRepo = definitionRepo;
    }

    public WorkflowDefinition requireDefinition(UUID tenantId, UUID definitionId) {
        return definitionRepo.findByIdAndTenantId(definitionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkflowDefinition not found: " + definitionId));
    }
}
