package com.flownexus.integration;

import com.flownexus.modules.notifications.application.OutboxClaimService;
import com.flownexus.modules.notifications.application.OutboxConsumerDeduplicationService;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.outbox.OutboxEnvelope;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "flownexus.outbox.worker-enabled=false")
@ActiveProfiles("postgres")
class PostgresP0BOutboxConcurrencyTest {

    @Autowired private OrganizationRepository orgRepo;
    @Autowired private OutboxEventRepository outboxRepo;
    @Autowired private OutboxClaimService claimService;
    @Autowired private OutboxConsumerDeduplicationService dedupService;
    @Autowired private TransactionTemplate txTemplate;

    @Test
    void postgresSkipLockedClaimsDistinctEventsAcrossConcurrentWorkers() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "PG Outbox " + tenantId.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));

        Set<UUID> createdIds = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            OutboxEvent ev = outboxRepo.save(new OutboxEvent(
                    tenantId, "PG_TEST", UUID.randomUUID(), "PG_CONCURRENT_EVENT", "{\"i\":" + i + "}"));
            createdIds.add(ev.getId());
        }

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<List<OutboxEnvelope>> worker1 = () -> {
                ready.countDown();
                go.await();
                return claimService.claimBatch("pg-w1", Duration.ofSeconds(60), 3);
            };
            Callable<List<OutboxEnvelope>> worker2 = () -> {
                ready.countDown();
                go.await();
                return claimService.claimBatch("pg-w2", Duration.ofSeconds(60), 3);
            };

            Future<List<OutboxEnvelope>> f1 = pool.submit(worker1);
            Future<List<OutboxEnvelope>> f2 = pool.submit(worker2);
            ready.await();
            go.countDown();

            List<OutboxEnvelope> c1 = f1.get();
            List<OutboxEnvelope> c2 = f2.get();

            Set<UUID> claimed1 = c1.stream().map(OutboxEnvelope::eventId).collect(java.util.stream.Collectors.toSet());
            Set<UUID> claimed2 = c2.stream().map(OutboxEnvelope::eventId).collect(java.util.stream.Collectors.toSet());

            // Zero overlap between concurrent workers due to FOR UPDATE SKIP LOCKED
            assertThat(claimed1).doesNotContainAnyElementsOf(claimed2);
            assertThat(claimed1.size() + claimed2.size()).isLessThanOrEqualTo(6);
        } finally {
            pool.shutdownNow();
        }

        // Verify atomic consumer deduplication in PostgreSQL 16.14
        UUID sampleId = createdIds.iterator().next();
        Boolean first = txTemplate.execute(s -> dedupService.tryAcquire(tenantId, sampleId, "PgConsumer"));
        Boolean second = txTemplate.execute(s -> dedupService.tryAcquire(tenantId, sampleId, "PgConsumer"));
        assertThat(first).isTrue();
        assertThat(second).isFalse();
    }
}
