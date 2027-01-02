package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgDispatchOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgDispatchOrderRepository extends JpaRepository<MfgDispatchOrder, UUID> {
    List<MfgDispatchOrder> findAllByTenantIdAndSalesOrderId(UUID tenantId, UUID salesOrderId);
    Optional<MfgDispatchOrder> findByTenantIdAndDispatchIdempotencyKey(UUID tenantId, String key);
    List<MfgDispatchOrder> findAllByTenantId(UUID tenantId);
}
