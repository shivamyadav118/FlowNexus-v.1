package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgWorkOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgWorkOrderRepository extends JpaRepository<MfgWorkOrder, UUID> {
    List<MfgWorkOrder> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    List<MfgWorkOrder> findAllByTenantIdAndSagaId(UUID tenantId, UUID sagaId);
    Optional<MfgWorkOrder> findByIdAndTenantId(UUID id, UUID tenantId);
    long countByTenantIdAndStatusIn(UUID tenantId, List<String> statuses);
}
