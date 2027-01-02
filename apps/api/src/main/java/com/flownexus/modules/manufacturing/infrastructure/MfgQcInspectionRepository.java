package com.flownexus.modules.manufacturing.infrastructure;

import com.flownexus.modules.manufacturing.domain.MfgQcInspection;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface MfgQcInspectionRepository extends JpaRepository<MfgQcInspection, UUID> {
    List<MfgQcInspection> findAllByTenantIdAndBatchId(UUID tenantId, UUID batchId);
}
