package com.flownexus.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.dashboardengine.spi.DashboardWidgetDataProvider;
import com.flownexus.modules.manufacturing.application.ManufacturingOrderSagaHandler;
import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.application.MfgWidgetAdapter;
import com.flownexus.modules.manufacturing.domain.*;
import com.flownexus.modules.manufacturing.infrastructure.*;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.platform.domain.Organization;
import com.flownexus.modules.platform.domain.OrganizationStatus;
import com.flownexus.modules.platform.infrastructure.OrganizationRepository;
import com.flownexus.sharedkernel.outbox.OutboxEnvelope;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class PhaseP4ManufacturingSagaTest {

    @Autowired private OrganizationRepository orgRepo;
    @Autowired private ManufacturingService mfgService;
    @Autowired private ManufacturingOrderSagaHandler sagaHandler;
    @Autowired private MfgWidgetAdapter mfgWidgetAdapter;
    @Autowired private MfgPurchaseRequisitionRepository prRepo;
    @Autowired private MfgInventoryLedgerRepository ledgerRepo;
    @Autowired private MfgStockReservationRepository reservationRepo;
    @Autowired private MfgFinishedGoodsLotRepository fgLotRepo;
    @Autowired private MfgOrderSagaRepository sagaRepo;
    @Autowired private NotificationService notificationService;

    @Test
    void tenThousandFansLifecycleAndCr18Invariants() {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "Apex Electricals " + tenantId.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));

        // Catalog: UOM, Finished Good, Raw Materials, BOM
        mfgService.createUom(tenantId, "PCS", "Pieces");
        MfgProduct fan = mfgService.createProduct(tenantId, "FAN-100", "Ceiling Fan 48in", "FINISHED_GOOD", "PCS");
        MfgProduct motor = mfgService.createProduct(tenantId, "MOTOR-01", "BLDC Motor", "RAW_MATERIAL", "PCS");
        MfgProduct blade = mfgService.createProduct(tenantId, "BLADE-01", "Aluminum Blade", "RAW_MATERIAL", "PCS");
        mfgService.addBomItem(tenantId, fan.getId(), motor.getId(), 1L, 1);
        mfgService.addBomItem(tenantId, fan.getId(), blade.getId(), 3L, 1);

        // Seed partial raw materials (enough motors for 4,000 fans; enough blades for 10,000 fans)
        mfgService.seedStock(tenantId, motor.getId(), 4_000L, "OPEN-M1", actorId);
        mfgService.seedStock(tenantId, blade.getId(), 30_000L, "OPEN-B1", actorId);

        // Step 1: Submit 10,000 Fans SalesOrder with Idempotency-Key
        UUID wfInstanceId = UUID.randomUUID();
        var res1 = mfgService.submitSalesOrder(tenantId, orgId, "SO-10000", "Metro Distributors",
                fan.getId(), 10_000L, "idem-so-10k", wfInstanceId, actorId, "TENANT_ORG_ADMIN");
        var res2 = mfgService.submitSalesOrder(tenantId, orgId, "SO-10000", "Metro Distributors",
                fan.getId(), 10_000L, "idem-so-10k", wfInstanceId, actorId, "TENANT_ORG_ADMIN");
        assertThat(res2.order().getId()).isEqualTo(res1.order().getId());
        assertThat(res1.saga().getState()).isEqualTo("AWAITING_COMMERCIAL_APPROVAL");

        // Step 2-4: Outbox WorkflowOutcomeEvent(APPROVED) consumed via dedup handler -> Shortage -> PR
        String payload = "{\"instanceId\":\"" + wfInstanceId + "\",\"outcome\":\"APPROVED\"}";
        var outboxEvent = notificationService.recordOutboxEvent(
                tenantId, "WORKFLOW_INSTANCE", wfInstanceId, "WORKFLOW_OUTCOME", payload);
        OutboxEnvelope envelope = new OutboxEnvelope(
                outboxEvent.getId(), tenantId, "corr-1", "WORKFLOW_INSTANCE", wfInstanceId,
                "WORKFLOW_OUTCOME", payload, 1, Instant.now());
        sagaHandler.handle(envelope);
        // Redelivery of same eventId must be deduplicated without error or double mutation
        sagaHandler.handle(envelope);

        MfgOrderSaga sagaAfterApprove = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res1.order().getId()).orElseThrow();
        assertThat(sagaAfterApprove.getState()).isEqualTo("AWAITING_PROCUREMENT");

        List<MfgPurchaseRequisition> prs = prRepo.findAllByTenantIdAndSagaId(tenantId, sagaAfterApprove.getId());
        assertThat(prs).hasSize(1);
        assertThat(prs.get(0).getRequestedQty()).isEqualTo(6_000L);

        // CR-18 #1 & #2: Partial GRNs + Duplicate GRN rejection
        mfgService.recordGoodsReceipt(tenantId, prs.get(0).getId(), 2_500L, "GRN-001", "LOT-M-1", actorId);
        assertThat(sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res1.order().getId()).orElseThrow().getState())
                .isEqualTo("AWAITING_PROCUREMENT");
        assertThatThrownBy(() -> mfgService.recordGoodsReceipt(
                tenantId, prs.get(0).getId(), 2_500L, "GRN-001", "LOT-M-1", actorId))
                .isInstanceOf(IllegalStateException.class);

        mfgService.recordGoodsReceipt(tenantId, prs.get(0).getId(), 3_500L, "GRN-002", "LOT-M-2", actorId);
        assertThat(sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res1.order().getId()).orElseThrow().getState())
                .isEqualTo("MATERIALS_RESERVED");

        // Step 9-11: Schedule & Start Work Order, record Batch (yield invariant + scrap + rework)
        MfgWorkOrder wo = mfgService.scheduleWorkOrder(tenantId, res1.order().getId(), null, null, 10_000L, actorId);
        mfgService.startWorkOrder(tenantId, wo.getId());

        // CR-18 #8: Yield invariant violation rejected
        assertThatThrownBy(() -> mfgService.recordProductionBatch(
                tenantId, wo.getId(), "BATCH-BAD", 1000, 900, 50, 0, null, actorId))
                .isInstanceOf(IllegalArgumentException.class);

        MfgProductionBatch batch = mfgService.recordProductionBatch(
                tenantId, wo.getId(), "BATCH-01", 10_000L, 10_000L, 0L, 0L, null, actorId);
        assertThat(batch.getStatus()).isEqualTo("AWAITING_QC");

        // Step 13-14: QC PASS -> FinishedGoodsLot created
        mfgService.recordQcInspection(tenantId, batch.getId(), "PASS", "All 10k passed", "FG-LOT-10K", "[\"LOT-M-1\",\"LOT-M-2\"]", actorId);
        List<MfgFinishedGoodsLot> lots = fgLotRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
        assertThat(lots).hasSize(1);
        assertThat(lots.get(0).getAvailableQty()).isEqualTo(10_000L);

        // Step 15-18: Partial Dispatch + Duplicate Dispatch Idempotency + Full Dispatch
        mfgService.dispatchOrder(tenantId, orgId, res1.order().getId(), lots.get(0).getId(), 4_000L, "TRUCK-1", "disp-1", actorId, "TENANT_ORG_ADMIN");
        mfgService.dispatchOrder(tenantId, orgId, res1.order().getId(), lots.get(0).getId(), 4_000L, "TRUCK-1", "disp-1", actorId, "TENANT_ORG_ADMIN");
        assertThat(sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res1.order().getId()).orElseThrow().getState())
                .isEqualTo("PARTIALLY_DISPATCHED");

        mfgService.dispatchOrder(tenantId, orgId, res1.order().getId(), lots.get(0).getId(), 6_000L, "TRUCK-2", "disp-2", actorId, "TENANT_ORG_ADMIN");
        assertThat(sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res1.order().getId()).orElseThrow().getState())
                .isEqualTo("COMPLETED");

        // CR-18 #19: Reconciliation must be balanced
        var report = mfgService.reconcile(tenantId);
        assertThat(report.balanced()).isTrue();
        assertThat(report.mismatches()).isEmpty();

        // CR-13: MfgWidgetAdapter SPI query
        var kpi = mfgWidgetAdapter.queryWidgetData(new DashboardWidgetDataProvider.WidgetQueryContext(
                tenantId, actorId, Set.of("TENANT_ORG_ADMIN"), Map.of(), 0, 20));
        assertThat(kpi.widgetType()).isEqualTo("MFG_OPERATIONS_KPI");
        assertThat(kpi.data().get("dispatchedUnits")).isEqualTo(10_000L);
    }

    @Test
    void reservationExpirationAndOrderCancellationReleaseStock() {
        UUID orgId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        orgRepo.save(new Organization(orgId, tenantId, "CancelCo " + tenantId.toString().substring(0, 6),
                OrganizationStatus.ACTIVE, Instant.now()));

        MfgProduct fg = mfgService.createProduct(tenantId, "LED-10", "LED Bulb", "FINISHED_GOOD", "PCS");
        MfgProduct chip = mfgService.createProduct(tenantId, "CHIP-10", "LED Driver", "RAW_MATERIAL", "PCS");
        mfgService.addBomItem(tenantId, fg.getId(), chip.getId(), 1L, 1);
        mfgService.seedStock(tenantId, chip.getId(), 100L, "OPEN-LED", actorId);

        var res = mfgService.submitSalesOrder(tenantId, orgId, "SO-LED-1", "City Lights",
                fg.getId(), 60L, "idem-led-1", null, actorId, "TENANT_ORG_ADMIN");
        mfgService.handleCommercialOutcome(tenantId, res.order().getId(), "APPROVED", actorId);
        assertThat(ledgerRepo.findByTenantIdAndProductId(tenantId, chip.getId()).orElseThrow().getReservedQty()).isEqualTo(60L);

        // CR-18 #5: Expire stale reservations
        int expired = mfgService.expireStaleReservations(tenantId, Instant.now().plusSeconds(90_000));
        assertThat(expired).isEqualTo(1);
        assertThat(ledgerRepo.findByTenantIdAndProductId(tenantId, chip.getId()).orElseThrow().getAvailableQty()).isEqualTo(100L);
        assertThat(sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res.order().getId()).orElseThrow().getState())
                .isEqualTo("RESERVATION_EXPIRED");

        // CR-18 #17 & #18: Cancel order & test compensation failure state
        mfgService.cancelSalesOrder(tenantId, orgId, res.order().getId(), "Customer cancelled", actorId, "TENANT_ORG_ADMIN");
        assertThat(sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res.order().getId()).orElseThrow().getState())
                .isEqualTo("CANCELLED");

        mfgService.markCompensationFailed(tenantId, res.order().getId(), "Simulated DLQ compensation error");
        assertThat(sagaRepo.findByTenantIdAndSalesOrderId(tenantId, res.order().getId()).orElseThrow().getState())
                .isEqualTo("COMPENSATION_FAILED");
    }
}
