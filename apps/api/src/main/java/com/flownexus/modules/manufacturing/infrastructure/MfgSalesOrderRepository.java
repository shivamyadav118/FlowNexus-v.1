package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgSalesOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgSalesOrderRepository extends JpaRepository<MfgSalesOrder, UUID> {
    List<MfgSalesOrder> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    Optional<MfgSalesOrder> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<MfgSalesOrder> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);
    long countByTenantIdAndStatusNotIn(UUID tenantId, List<String> excludedStatuses);
}
