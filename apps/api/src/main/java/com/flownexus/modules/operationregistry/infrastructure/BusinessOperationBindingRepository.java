package com.flownexus.modules.operationregistry.infrastructure;

import com.flownexus.modules.operationregistry.domain.BusinessOperationBinding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BusinessOperationBindingRepository extends JpaRepository<BusinessOperationBinding, UUID> {

    Optional<BusinessOperationBinding> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<BusinessOperationBinding> findByTenantIdAndWorkflowDefinitionIdAndWorkflowNodeId(
            UUID tenantId,
            UUID workflowDefinitionId,
            String workflowNodeId
    );

    List<BusinessOperationBinding> findAllByTenantIdAndWorkflowDefinitionId(
            UUID tenantId,
            UUID workflowDefinitionId
    );

    List<BusinessOperationBinding> findAllByTenantId(UUID tenantId);
}
