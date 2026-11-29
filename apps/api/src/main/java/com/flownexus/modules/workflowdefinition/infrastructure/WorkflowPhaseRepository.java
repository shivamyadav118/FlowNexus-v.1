package com.flownexus.modules.workflowdefinition.infrastructure;

import com.flownexus.modules.workflowdefinition.domain.WorkflowPhase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface WorkflowPhaseRepository extends JpaRepository<WorkflowPhase, UUID> {

    List<WorkflowPhase> findAllByWorkflowVersionIdAndTenantIdOrderByPhaseOrder(
            UUID workflowVersionId, UUID tenantId);

    void deleteAllByWorkflowVersionId(UUID workflowVersionId);
}
