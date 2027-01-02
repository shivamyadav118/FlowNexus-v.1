package com.flownexus.integration;

import com.flownexus.modules.audit.infrastructure.AuditEventRepository;
import com.flownexus.modules.identity.application.JwtTokenService;
import com.flownexus.modules.identity.domain.TenantUser;
import com.flownexus.modules.identity.domain.TenantUserStatus;
import com.flownexus.modules.identity.infrastructure.TenantUserRepository;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.notifications.application.OutboxAckService;
import com.flownexus.modules.notifications.application.OutboxConsumerDeduplicationService;
import com.flownexus.modules.notifications.application.OutboxDispatcher;
import com.flownexus.modules.notifications.domain.OutboxEvent;
import com.flownexus.modules.notifications.domain.OutboxStatus;
import com.flownexus.modules.notifications.infrastructure.OutboxEventRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.outbox.OutboxEnvelope;
import com.flownexus.sharedkernel.outbox.OutboxEventHandler;
import com.flownexus.sharedkernel.security.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "flownexus.outbox.worker-enabled=false",
        "flownexus.outbox.base-backoff-ms=100",
        "flownexus.outbox.max-backoff-ms=500"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PhaseP0BOutboxHardeningTest {

    @TestConfiguration
    static class TestHandlersConfig {
        static final AtomicBoolean FAIL_NEXT = new AtomicBoolean(false);
        static final AtomicInteger PROCESSED_COUNT = new AtomicInteger(0);
        static final AtomicBoolean SIMULATE_CRASH_AFTER_CONSUMER_COMMIT = new AtomicBoolean(false);

        @Bean
        OutboxEventHandler p0bTestHandler(
                OutboxConsumerDeduplicationService dedupService,
                TransactionTemplate txTemplate
        ) {
            return new OutboxEventHandler() {
                @Override
                public boolean supports(String eventType, String aggregateType) {
                    return "P0B_TEST_EVENT".equals(eventType);
                }

                @Override
                public void handle(OutboxEnvelope envelope) {
                    // Verify TenantContext propagated to background worker
                    UUID ctxTenant = TenantContext.requireTenantId();
                    assertThat(ctxTenant).isEqualTo(envelope.tenantId());

                    if (FAIL_NEXT.get()) {
                        throw new IllegalStateException("Simulated downstream timeout");
                    }

                    // Consumer runs its own local ACID transaction with dedup
                    txTemplate.executeWithoutResult(status -> {
                        if (dedupService.tryAcquire(envelope.tenantId(), envelope.eventId(), "P0BTestConsumer")) {
                            PROCESSED_COUNT.incrementAndGet();
                        }
                    });

                    if (SIMULATE_CRASH_AFTER_CONSUMER_COMMIT.compareAndSet(true, false)) {
                        throw new IllegalStateException("Simulated producer crash before Tx B ack");
                    }
                }
            };
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private OrganizationRepository orgRepo;
    @Autowired private OutboxEventRepository outboxRepo;
    @Autowired private OutboxDispatcher outboxDispatcher;
    @Autowired private OutboxAckService outboxAckService;
    @Autowired private NotificationService notificationService;
    @Autowired private AuditEventRepository auditEventRepository;
    @Autowired private TenantUserRepository tenantUserRepository;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private TransactionTemplate txTemplate;

    private record OrgPair(UUID orgId, UUID tenantId) {}

    private OrgPair createTenantOrg(String suffix) {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "P0B Org " + suffix,
                OrganizationStatus.ACTIVE, Instant.now()));
        return new OrgPair(orgId, tenantId);
    }

    private String issueActiveUserToken(OrgPair org, String email, String role) {
        UUID userId = UUID.randomUUID();
        TenantUser user = new TenantUser(
                userId, org.tenantId(), org.orgId(), email,
                "User " + role, "{noop}pass", TenantUserStatus.ACTIVE, Instant.now());
        user.markEmailVerified(Instant.now());
        user = tenantUserRepository.save(user);
        return jwtTokenService.issueTenantToken(
                userId, org.tenantId(), org.orgId(), email, Set.of(role), user.getTokenVersion()).token();
    }

    @Test
    void happyPathAndProducerCrashBeforeAckUsesConsumerDedup() {
        // Reset FAIL_NEXT in case test order varies
        TestHandlersConfig.FAIL_NEXT.set(false);
        TestHandlersConfig.PROCESSED_COUNT.set(0);
        TestHandlersConfig.SIMULATE_CRASH_AFTER_CONSUMER_COMMIT.set(true);

        UUID tenantId = createTenantOrg("dedup").tenantId();
        OutboxEvent event = notificationService.recordOutboxEvent(
                tenantId, "TEST_AGG", UUID.randomUUID(), "P0B_TEST_EVENT", "{\"ok\":true}");

        // First dispatch: consumer commits, then simulated crash occurs before Tx B ack
        outboxDispatcher.dispatchBatch();
        OutboxEvent afterCrash = outboxRepo.findById(event.getId()).orElseThrow();
        assertThat(afterCrash.getStatus()).isEqualTo(OutboxStatus.RETRY_SCHEDULED);
        assertThat(afterCrash.getAttemptCount()).isEqualTo(1);
        assertThat(TestHandlersConfig.PROCESSED_COUNT.get()).isEqualTo(1);

        // Make immediately due again and redeliver
        txTemplate.executeWithoutResult(s -> {
            OutboxEvent e = outboxRepo.findById(event.getId()).orElseThrow();
            e.scheduleRetry("redeliver", Instant.now().minusSeconds(1));
            outboxRepo.save(e);
        });

        outboxDispatcher.dispatchBatch();
        OutboxEvent finalEvent = outboxRepo.findById(event.getId()).orElseThrow();
        assertThat(finalEvent.getStatus()).isEqualTo(OutboxStatus.DISPATCHED);
        // Consumer deduplicated the redelivery: processed count remains 1!
        assertThat(TestHandlersConfig.PROCESSED_COUNT.get()).isEqualTo(1);
    }

    @Test
    void retryExhaustionMovesToDeadLetterAndAuthorizedReplayRestoresPending() throws Exception {
        TestHandlersConfig.FAIL_NEXT.set(true);
        OrgPair orgA = createTenantOrg("dlqA");
        OrgPair orgB = createTenantOrg("dlqB");
        UUID tenantA = orgA.tenantId();

        OutboxEvent ev = outboxRepo.save(new OutboxEvent(
                tenantA, "TEST_AGG", UUID.randomUUID(), "P0B_TEST_EVENT", "{}", "corr-1", 2));

        // Attempt 1 -> RETRY_SCHEDULED
        outboxDispatcher.dispatchBatch();
        OutboxEvent after1 = outboxRepo.findById(ev.getId()).orElseThrow();
        assertThat(after1.getStatus()).isEqualTo(OutboxStatus.RETRY_SCHEDULED);
        assertThat(after1.getAttemptCount()).isEqualTo(1);

        // Attempt 2 -> DEAD_LETTER
        txTemplate.executeWithoutResult(s -> {
            OutboxEvent e = outboxRepo.findById(ev.getId()).orElseThrow();
            e.scheduleRetry("retry", Instant.now().minusSeconds(1));
            outboxRepo.save(e);
        });
        outboxDispatcher.dispatchBatch();
        OutboxEvent dlq = outboxRepo.findById(ev.getId()).orElseThrow();
        assertThat(dlq.getStatus()).isEqualTo(OutboxStatus.DEAD_LETTER);
        assertThat(dlq.getDeadLetteredAt()).isNotNull();

        // Cross-tenant replay returns 404
        String adminBToken = issueActiveUserToken(orgB, "admin-b@p0b.test", "ROLE_TENANT_ORG_ADMIN");
        mockMvc.perform(post("/api/outbox/" + ev.getId() + "/replay")
                        .header("Authorization", "Bearer " + adminBToken))
                .andExpect(status().isNotFound());

        // Non-admin employee in tenantA returns 403
        String empAToken = issueActiveUserToken(orgA, "emp-a@p0b.test", "ROLE_TENANT_EMPLOYEE");
        mockMvc.perform(post("/api/outbox/" + ev.getId() + "/replay")
                        .header("Authorization", "Bearer " + empAToken))
                .andExpect(status().isForbidden());

        // Authorized Org Admin in tenantA replays -> PENDING + AuditEvent
        String adminAToken = issueActiveUserToken(orgA, "admin-a@p0b.test", "ROLE_TENANT_ORG_ADMIN");
        mockMvc.perform(post("/api/outbox/" + ev.getId() + "/replay")
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attemptCount").value(0));

        assertThat(auditEventRepository.findByTenantIdOrderByOccurredAtDesc(tenantA).stream()
                .anyMatch(a -> "OUTBOX_EVENT".equals(a.getEntityType()) && "REPLAY".equals(a.getAction())))
                .isTrue();
    }

    @Test
    void expiredInFlightLeaseIsReclaimedBySweeper() {
        TestHandlersConfig.FAIL_NEXT.set(false);
        UUID tenantId = createTenantOrg("lease").tenantId();
        OutboxEvent ev = new OutboxEvent(
                tenantId, "TEST_AGG", UUID.randomUUID(), "P0B_TEST_EVENT", "{}", null, 3);
        ev.claim("dead-worker", java.time.Duration.ofSeconds(-10), Instant.now());
        ev = outboxRepo.save(ev);
        assertThat(ev.getStatus()).isEqualTo(OutboxStatus.IN_FLIGHT);

        int reclaimed = outboxAckService.reclaimExpiredLeases();
        assertThat(reclaimed).isGreaterThanOrEqualTo(1);

        OutboxEvent afterSweep = outboxRepo.findById(ev.getId()).orElseThrow();
        assertThat(afterSweep.getStatus()).isEqualTo(OutboxStatus.RETRY_SCHEDULED);
        assertThat(afterSweep.getLockedBy()).isNull();
    }
}
