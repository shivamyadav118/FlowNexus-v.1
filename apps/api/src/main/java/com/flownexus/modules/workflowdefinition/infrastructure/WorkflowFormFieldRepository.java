package com.flownexus.modules.workflowdefinition.infrastructure;

import com.flownexus.modules.workflowdefinition.domain.WorkflowFormField;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowFormFieldRepository extends JpaRepository<WorkflowFormField, UUID> {

    Optional<WorkflowFormField> findByIdAndTenantId(UUID id, UUID tenantId);

    List<WorkflowFormField> findAllByWorkflowVersionIdAndTenantIdOrderByFieldOrder(
            UUID workflowVersionId, UUID tenantId);

    List<WorkflowFormField> findAllByPhaseIdAndTenantIdOrderByFieldOrder(UUID phaseId, UUID tenantId);

    void deleteAllByPhaseIdAndTenantId(UUID phaseId, UUID tenantId);
}
