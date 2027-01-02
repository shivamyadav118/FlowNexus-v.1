package com.flownexus.modules.notifications.application;

import com.flownexus.modules.notifications.domain.OutboxConsumerDedup;
import com.flownexus.modules.notifications.infrastructure.OutboxConsumerDedupRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.UUID;

/**
 * Consumer-side transactional deduplication (OUTBOX-01 / CR-16).
 * Executes inside the consumer's active local ACID transaction so duplicate
 * at-least-once deliveries (including producer-crash-before-ack) are ignored atomically.
 */
@Service
public class OutboxConsumerDeduplicationService {

    private final OutboxConsumerDedupRepository dedupRepo;
    private final boolean isPostgres;

    public OutboxConsumerDeduplicationService(OutboxConsumerDedupRepository dedupRepo, DataSource dataSource) {
        this.dedupRepo = dedupRepo;
        this.isPostgres = detectPostgres(dataSource);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean tryAcquire(UUID tenantId, UUID eventId, String consumerName) {
        if (isPostgres) {
            int inserted = dedupRepo.insertIgnore(
                    UUID.randomUUID(),
                    tenantId,
                    eventId,
                    consumerName,
                    Instant.now()
            );
            return inserted > 0;
        }
        if (dedupRepo.existsByTenantIdAndEventIdAndConsumerName(tenantId, eventId, consumerName)) {
            return false;
        }
        dedupRepo.saveAndFlush(new OutboxConsumerDedup(tenantId, eventId, consumerName));
        return true;
    }

    private static boolean detectPostgres(DataSource dataSource) {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase().contains("postgresql");
        } catch (Exception ex) {
            return false;
        }
    }
}
