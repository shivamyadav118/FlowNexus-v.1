package com.flownexus.modules.workflowdefinition.infrastructure;

import com.flownexus.modules.workflowdefinition.domain.WorkflowVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowVersionRepository extends JpaRepository<WorkflowVersion, UUID> {

    Optional<WorkflowVersion> findByIdAndTenantId(UUID id, UUID tenantId);

    List<WorkflowVersion> findAllByWorkflowDefinitionIdAndTenantId(UUID definitionId, UUID tenantId);

    Optional<WorkflowVersion> findTopByWorkflowDefinitionIdAndTenantIdOrderByVersionNumberDesc(
            UUID definitionId, UUID tenantId);
}
