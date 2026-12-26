package com.flownexus.modules.workflowdefinition.infrastructure;

import com.flownexus.modules.workflowdefinition.domain.WorkflowCondition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowConditionRepository extends JpaRepository<WorkflowCondition, UUID> {

    Optional<WorkflowCondition> findByIdAndTenantId(UUID id, UUID tenantId);

    List<WorkflowCondition> findAllByWorkflowVersionIdAndTenantId(UUID workflowVersionId, UUID tenantId);

    List<WorkflowCondition> findAllByPhaseIdAndTenantId(UUID phaseId, UUID tenantId);

    void deleteAllByPhaseIdAndTenantId(UUID phaseId, UUID tenantId);
}
