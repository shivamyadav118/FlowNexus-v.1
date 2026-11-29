package com.flownexus.modules.workflowdefinition.infrastructure;

import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinition;
import com.flownexus.modules.workflowdefinition.domain.WorkflowDefinitionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinition, UUID> {

    Optional<WorkflowDefinition> findByIdAndTenantId(UUID id, UUID tenantId);

    List<WorkflowDefinition> findAllByTenantId(UUID tenantId);

    List<WorkflowDefinition> findAllByTenantIdAndStatus(UUID tenantId, WorkflowDefinitionStatus status);

    List<WorkflowDefinition> findAllByTenantIdAndDepartmentId(UUID tenantId, UUID departmentId);
}
