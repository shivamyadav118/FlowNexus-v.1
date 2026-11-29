package com.flownexus.modules.sla.infrastructure;

import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.sla.domain.SlaTracker;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SlaTrackerRepository extends JpaRepository<SlaTracker, UUID> {

    List<SlaTracker> findAllByTenantId(UUID tenantId);

    List<SlaTracker> findAllByTenantIdAndStatusIn(UUID tenantId, List<SlaStatus> statuses);

    Optional<SlaTracker> findByTaskIdAndTenantId(UUID taskId, UUID tenantId);

    List<SlaTracker> findAllByInstanceIdAndTenantId(UUID instanceId, UUID tenantId);
}
