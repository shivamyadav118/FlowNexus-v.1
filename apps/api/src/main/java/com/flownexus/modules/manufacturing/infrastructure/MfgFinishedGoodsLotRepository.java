package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgFinishedGoodsLot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MfgFinishedGoodsLotRepository extends JpaRepository<MfgFinishedGoodsLot, UUID> {
    List<MfgFinishedGoodsLot> findAllByTenantIdOrderByCreatedAtDesc(UUID tenantId);
    Optional<MfgFinishedGoodsLot> findByIdAndTenantId(UUID id, UUID tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM MfgFinishedGoodsLot f WHERE f.id = :id AND f.tenantId = :tenantId")
    Optional<MfgFinishedGoodsLot> findByIdAndTenantIdForUpdate(@Param("id") UUID id, @Param("tenantId") UUID tenantId);
}
