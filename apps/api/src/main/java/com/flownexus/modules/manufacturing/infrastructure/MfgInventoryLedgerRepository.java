package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgInventoryLedger;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgInventoryLedgerRepository extends JpaRepository<MfgInventoryLedger, UUID> {
    List<MfgInventoryLedger> findAllByTenantId(UUID tenantId);
    Optional<MfgInventoryLedger> findByTenantIdAndProductId(UUID tenantId, UUID productId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM MfgInventoryLedger l WHERE l.tenantId = :tenantId AND l.productId = :productId")
    Optional<MfgInventoryLedger> findByTenantIdAndProductIdForUpdate(@Param("tenantId") UUID tenantId,
                                                                     @Param("productId") UUID productId);
}
