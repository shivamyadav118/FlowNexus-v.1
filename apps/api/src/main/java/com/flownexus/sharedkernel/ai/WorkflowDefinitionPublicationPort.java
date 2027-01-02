package com.flownexus.sharedkernel.ai;

import java.util.List;
import java.util.UUID;

/**
 * Generic publication port for AI-proposed workflow definitions (AI-WF-DEC-01 / CR-10).
 * Always creates an un-published DRAFT workflow requiring explicit validation and publication.
 */
public interface WorkflowDefinitionPublicationPort {

    record PhaseSpec(
            int sequenceOrder,
            String nodeType,
            String name,
            String targetDepartmentName,
            String targetRoleCode,
            String operationCode,
            String approvalRule
    ) {
        public PhaseSpec(int sequenceOrder, String nodeType, String name, String targetDepartmentName, String targetRoleCode) {
            this(sequenceOrder, nodeType, name, targetDepartmentName, targetRoleCode, null, null);
        }
    }

    record WorkflowProposalPayload(
            String name,
            String description,
            String category,
            List<PhaseSpec> phases
    ) {}

    UUID publishDraft(UUID tenantId, UUID organizationId, UUID actorId, WorkflowProposalPayload payload);
}
