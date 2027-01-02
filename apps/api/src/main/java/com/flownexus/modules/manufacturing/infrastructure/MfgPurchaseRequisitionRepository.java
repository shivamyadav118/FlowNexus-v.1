package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgPurchaseRequisition;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgPurchaseRequisitionRepository extends JpaRepository<MfgPurchaseRequisition, UUID> {
    List<MfgPurchaseRequisition> findAllByTenantIdAndSagaId(UUID tenantId, UUID sagaId);
    Optional<MfgPurchaseRequisition> findByIdAndTenantId(UUID id, UUID tenantId);
}
