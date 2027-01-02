package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgProductionBatch;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgProductionBatchRepository extends JpaRepository<MfgProductionBatch, UUID> {
    List<MfgProductionBatch> findAllByTenantIdAndWorkOrderIdOrderByCreatedAtAsc(UUID tenantId, UUID workOrderId);
    Optional<MfgProductionBatch> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<MfgProductionBatch> findByTenantIdAndQcWorkflowInstanceId(UUID tenantId, UUID qcWorkflowInstanceId);
    long countByTenantIdAndStatus(UUID tenantId, String status);
}
