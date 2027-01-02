package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgOrderSaga;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgOrderSagaRepository extends JpaRepository<MfgOrderSaga, UUID> {
    List<MfgOrderSaga> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    Optional<MfgOrderSaga> findByTenantIdAndSalesOrderId(UUID tenantId, UUID salesOrderId);
    Optional<MfgOrderSaga> findByTenantIdAndWorkflowInstanceId(UUID tenantId, UUID workflowInstanceId);
    long countByTenantIdAndStateNotIn(UUID tenantId, List<String> terminalStates);
}
