package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgInventoryLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface MfgInventoryLedgerEntryRepository extends JpaRepository<MfgInventoryLedgerEntry, UUID> {
    List<MfgInventoryLedgerEntry> findAllByTenantIdAndProductIdOrderByCreatedAtAsc(UUID tenantId, UUID productId);
}
