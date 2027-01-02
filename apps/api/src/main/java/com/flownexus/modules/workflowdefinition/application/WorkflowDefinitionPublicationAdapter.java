package com.flownexus.modules.workflowdefinition.application;

import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.organization.domain.Department;
import com.flownexus.modules.workflowdefinition.domain.NodeType;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowVersion;
import com.flownexus.modules.workflowdefinition.infrastructure.WorkflowVersionRepository;
import com.flownexus.sharedkernel.ai.WorkflowDefinitionPublicationPort;
import com.flownexus.sharedkernel.security.TenantContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Publishes AI-proposed workflows strictly as DRAFTs (AI-WF-DEC-01 Option A).
 */
@Component
public class WorkflowDefinitionPublicationAdapter implements WorkflowDefinitionPublicationPort {

    private final WorkflowDefinitionService definitionService;
    private final WorkflowVersionRepository versionRepo;
    private final OrganizationStructureService orgService;

    public WorkflowDefinitionPublicationAdapter(
            WorkflowDefinitionService definitionService,
            WorkflowVersionRepository versionRepo,
            OrganizationStructureService orgService
    ) {
        this.definitionService = definitionService;
        this.versionRepo = versionRepo;
        this.orgService = orgService;
    }

    @Override
    @Transactional
    public UUID publishDraft(UUID tenantId, UUID organizationId, UUID actorId, WorkflowProposalPayload payload) {
        var actor = TenantContext.requireTenantPrincipal();
        WorkflowDefinition draft = definitionService.createDraft(
                tenantId, organizationId, null, payload.name(), payload.description(), payload.category(), actor);

        WorkflowVersion draftVersion = versionRepo
                .findTopByWorkflowDefinitionIdAndTenantIdOrderByVersionNumberDesc(draft.getId(), tenantId)
                .orElseThrow(() -> new IllegalStateException("Draft version missing after creation"));

        Map<String, UUID> deptByName = new HashMap<>();
        for (Department d : orgService.listActiveDepartments(tenantId)) {
            deptByName.put(d.getName().trim().toLowerCase(), d.getId());
        }

        if (payload.phases() != null) {
            for (PhaseSpec p : payload.phases()) {
                NodeType type = NodeType.valueOf(p.nodeType().trim().toUpperCase());
                UUID deptId = p.targetDepartmentName() != null
                        ? deptByName.get(p.targetDepartmentName().trim().toLowerCase())
                        : null;
                String configJson = (p.operationCode() != null && !p.operationCode().isBlank())
                        ? "{\"operationCode\":\"" + p.operationCode().trim().replace("\"", "") + "\"}"
                        : null;
                definitionService.addPhase(
                        tenantId, draftVersion.getId(), p.sequenceOrder(), type, p.name(), configJson, deptId, p.targetRoleCode());
            }
        }
        return draft.getId();
    }
}
