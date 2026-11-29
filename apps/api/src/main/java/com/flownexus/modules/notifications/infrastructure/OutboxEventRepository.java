package com.flownexus.modules.notifications.infrastructure;

import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.domain.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    List<OutboxEvent> findAllByTenantIdAndStatusOrderByCreatedAtAsc(UUID tenantId, OutboxStatus status);
}
