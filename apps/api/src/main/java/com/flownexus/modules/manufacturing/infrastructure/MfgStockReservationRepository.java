package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgStockReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface MfgStockReservationRepository extends JpaRepository<MfgStockReservation, UUID> {
    List<MfgStockReservation> findAllByTenantIdAndSagaIdAndStatus(UUID tenantId, UUID sagaId, String status);
    List<MfgStockReservation> findAllByTenantIdAndStatusAndExpiresAtBefore(UUID tenantId, String status, Instant now);
}
