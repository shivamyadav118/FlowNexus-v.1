package com.flownexus.modules.notifications.infrastructure;

import com.flownexus.modules.notifications.domain.OutboxConsumerDedup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.UUID;

@Repository
public interface OutboxConsumerDedupRepository extends JpaRepository<OutboxConsumerDedup, UUID> {

    boolean existsByTenantIdAndEventIdAndConsumerName(UUID tenantId, UUID eventId, String consumerName);

    @Modifying
    @Query(value = """
            INSERT INTO outbox_consumer_dedup (id, tenant_id, event_id, consumer_name, processed_at)
            VALUES (:id, :tenantId, :eventId, :consumerName, :processedAt)
            ON CONFLICT (tenant_id, event_id, consumer_name) DO NOTHING
            """, nativeQuery = true)
    int insertIgnore(
            @Param("id") UUID id,
            @Param("tenantId") UUID tenantId,
            @Param("eventId") UUID eventId,
            @Param("consumerName") String consumerName,
            @Param("processedAt") Instant processedAt
    );
}
