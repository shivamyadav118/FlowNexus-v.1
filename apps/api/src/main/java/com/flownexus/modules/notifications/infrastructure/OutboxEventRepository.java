package com.flownexus.modules.notifications.infrastructure;

import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.domain.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    List<OutboxEvent> findAllByTenantIdAndStatusOrderByCreatedAtAsc(UUID tenantId, OutboxStatus status);

    Optional<OutboxEvent> findByIdAndTenantId(UUID id, UUID tenantId);

    long countByStatus(OutboxStatus status);

    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status IN ('PENDING', 'RETRY_SCHEDULED')
              AND next_attempt_at <= :now
            ORDER BY created_at ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findDueForClaimSkipLocked(@Param("now") Instant now, @Param("batchSize") int batchSize);

    @Query("""
            SELECT e FROM OutboxEvent e
            WHERE e.status = com.flownexus.modules.notifications.domain.OutboxStatus.IN_FLIGHT
              AND e.leaseExpiresAt < :now
            ORDER BY e.leaseExpiresAt ASC
            """)
    List<OutboxEvent> findExpiredInFlight(@Param("now") Instant now);
}
