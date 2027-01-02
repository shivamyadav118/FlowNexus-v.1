package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgBomItem;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface MfgBomItemRepository extends JpaRepository<MfgBomItem, UUID> {
    List<MfgBomItem> findAllByTenantIdAndFinishedProductIdAndActiveTrueOrderByComponentProductIdAsc(UUID tenantId, UUID finishedProductId);
}
