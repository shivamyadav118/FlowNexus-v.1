package com.flownexus.integration;

import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.domain.MfgProduct;
import com.flownexus.modules.manufacturing.infrastructure.MfgInventoryLedgerRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgOrderSagaRepository;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("postgres")
class PostgresP4ManufacturingConcurrencyTest {

    @Autowired private OrganizationRepository orgRepo;
    @Autowired private ManufacturingService mfgService;
    @Autowired private MfgInventoryLedgerRepository ledgerRepo;
    @Autowired private MfgOrderSagaRepository sagaRepo;

    @Test
    void concurrentStockReservationPreventsNegativeAvailableOnPostgres16() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "PG Mfg " + tenantId.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));

        MfgProduct fan = mfgService.createProduct(tenantId, "PG-FAN", "PG Fan", "FINISHED_GOOD", "PCS");
        MfgProduct motor = mfgService.createProduct(tenantId, "PG-MOTOR", "PG Motor", "RAW_MATERIAL", "PCS");
        mfgService.addBomItem(tenantId, fan.getId(), motor.getId(), 1L, 1);
        mfgService.seedStock(tenantId, motor.getId(), 100L, "PG-OPEN", actorId);

        var so1 = mfgService.submitSalesOrder(tenantId, orgId, "PG-SO-1", "Cust A",
                fan.getId(), 80L, "pg-idem-1", null, actorId, "TENANT_ORG_ADMIN");
        var so2 = mfgService.submitSalesOrder(tenantId, orgId, "PG-SO-2", "Cust B",
                fan.getId(), 80L, "pg-idem-2", null, actorId, "TENANT_ORG_ADMIN");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<String> f1 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mfgService.handleCommercialOutcome(tenantId, so1.order().getId(), "APPROVED", actorId).getState();
            });
            Future<String> f2 = pool.submit(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mfgService.handleCommercialOutcome(tenantId, so2.order().getId(), "APPROVED", actorId).getState();
            });
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            String s1 = f1.get(15, TimeUnit.SECONDS);
            String s2 = f2.get(15, TimeUnit.SECONDS);
            assertThat(List.of(s1, s2)).containsExactlyInAnyOrder("MATERIALS_RESERVED", "AWAITING_PROCUREMENT");

            var ledger = ledgerRepo.findByTenantIdAndProductId(tenantId, motor.getId()).orElseThrow();
            assertThat(ledger.getAvailableQty()).isEqualTo(20L);
            assertThat(ledger.getReservedQty()).isEqualTo(80L);
        } finally {
            pool.shutdownNow();
        }
    }
}
