package com.flownexus.modules.manufacturing.application;

import com.flownexus.modules.audit.application.AuditService;
import com.flownexus.modules.manufacturing.api.ManufacturingOrderEvent;
import com.flownexus.modules.manufacturing.domain.*;
import com.flownexus.modules.manufacturing.infrastructure.*;
import com.flownexus.modules.notifications.application.NotificationService;
import com.flownexus.modules.organization.application.OrganizationStructureService;
import com.flownexus.modules.workflowruntime.application.WorkflowRuntimeService;
import com.flownexus.sharedkernel.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class ManufacturingService {

    private final MfgUomRepository uomRepo;
    private final MfgProductRepository productRepo;
    private final MfgBomItemRepository bomRepo;
    private final MfgSalesOrderRepository salesOrderRepo;
    private final MfgOrderSagaRepository sagaRepo;
    private final MfgInventoryLedgerRepository ledgerRepo;
    private final MfgInventoryLedgerEntryRepository ledgerEntryRepo;
    private final MfgStockReservationRepository reservationRepo;
    private final MfgPurchaseRequisitionRepository prRepo;
    private final MfgGoodsReceiptRepository grnRepo;
    private final MfgWorkOrderRepository workOrderRepo;
    private final MfgProductionBatchRepository batchRepo;
    private final MfgQcInspectionRepository qcRepo;
    private final MfgFinishedGoodsLotRepository fgLotRepo;
    private final MfgDispatchOrderRepository dispatchRepo;
    private final OrganizationStructureService orgService;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final WorkflowRuntimeService workflowRuntimeService;

    public ManufacturingService(
            MfgUomRepository uomRepo,
            MfgProductRepository productRepo,
            MfgBomItemRepository bomRepo,
            MfgSalesOrderRepository salesOrderRepo,
            MfgOrderSagaRepository sagaRepo,
            MfgInventoryLedgerRepository ledgerRepo,
            MfgInventoryLedgerEntryRepository ledgerEntryRepo,
            MfgStockReservationRepository reservationRepo,
            MfgPurchaseRequisitionRepository prRepo,
            MfgGoodsReceiptRepository grnRepo,
            MfgWorkOrderRepository workOrderRepo,
            MfgProductionBatchRepository batchRepo,
            MfgQcInspectionRepository qcRepo,
            MfgFinishedGoodsLotRepository fgLotRepo,
            MfgDispatchOrderRepository dispatchRepo,
            OrganizationStructureService orgService,
            NotificationService notificationService,
            AuditService auditService,
            WorkflowRuntimeService workflowRuntimeService) {
        this.uomRepo = uomRepo;
        this.productRepo = productRepo;
        this.bomRepo = bomRepo;
        this.salesOrderRepo = salesOrderRepo;
        this.sagaRepo = sagaRepo;
        this.ledgerRepo = ledgerRepo;
        this.ledgerEntryRepo = ledgerEntryRepo;
        this.reservationRepo = reservationRepo;
        this.prRepo = prRepo;
        this.grnRepo = grnRepo;
        this.workOrderRepo = workOrderRepo;
        this.batchRepo = batchRepo;
        this.qcRepo = qcRepo;
        this.fgLotRepo = fgLotRepo;
        this.dispatchRepo = dispatchRepo;
        this.orgService = orgService;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.workflowRuntimeService = workflowRuntimeService;
    }

    // ─── Catalog & Initial Inventory ────────────────────────────────────────

    @Transactional
    public MfgUom createUom(UUID tenantId, String code, String name) {
        return uomRepo.findByTenantIdAndCode(tenantId, code.trim().toUpperCase())
                .orElseGet(() -> uomRepo.save(new MfgUom(tenantId, code, name)));
    }

    @Transactional
    public MfgProduct createProduct(UUID tenantId, String sku, String name, String productType, String uomCode) {
        return createProduct(tenantId, sku, name, productType, uomCode, 0L);
    }

    @Transactional
    public MfgProduct createProduct(UUID tenantId, String sku, String name, String productType, String uomCode, long reorderLevel) {
        if (reorderLevel < 0) {
            throw new IllegalArgumentException("reorderLevel must be >= 0");
        }
        if (productRepo.findByTenantIdAndSku(tenantId, sku.trim().toUpperCase()).isPresent()) {
            throw new IllegalStateException("Product SKU already exists: " + sku);
        }
        MfgProduct product = productRepo.save(new MfgProduct(tenantId, sku, name, productType, uomCode, reorderLevel));
        ledgerRepo.save(new MfgInventoryLedger(tenantId, product.getId(), 0L));
        return product;
    }

    @Transactional
    public MfgProduct updateProduct(UUID tenantId, UUID productId, String name, Long reorderLevel, Boolean active) {
        MfgProduct product = productRepo.findByIdAndTenantId(productId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
        product.update(name, reorderLevel, active);
        return productRepo.save(product);
    }

    @Transactional
    public MfgBomItem addBomItem(UUID tenantId, UUID finishedProductId, UUID componentProductId, long qtyPerUnit, int version) {
        productRepo.findByIdAndTenantId(finishedProductId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Finished product not found: " + finishedProductId));
        productRepo.findByIdAndTenantId(componentProductId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Component product not found: " + componentProductId));
        return bomRepo.save(new MfgBomItem(tenantId, finishedProductId, componentProductId, qtyPerUnit, version));
    }

    @Transactional
    public MfgInventoryLedger seedStock(UUID tenantId, UUID productId, long qty, String referenceNo, UUID actorId) {
        if (qty <= 0) throw new IllegalArgumentException("Seed quantity must be > 0");
        MfgInventoryLedger ledger = ledgerRepo.findByTenantIdAndProductIdForUpdate(tenantId, productId)
                .orElseGet(() -> ledgerRepo.save(new MfgInventoryLedger(tenantId, productId, 0L)));
        ledger.creditAvailable(qty);
        ledger = ledgerRepo.save(ledger);
        ledgerEntryRepo.save(new MfgInventoryLedgerEntry(
                tenantId, productId, "INITIAL_STOCK", qty, "OPENING_BALANCE", ledger.getId(), referenceNo, actorId));
        return ledger;
    }

    @Transactional(readOnly = true)
    public List<MfgProduct> listProducts(UUID tenantId) {
        return productRepo.findAllByTenantIdOrderBySkuAsc(tenantId);
    }

    @Transactional(readOnly = true)
    public List<MfgInventoryLedger> listInventory(UUID tenantId) {
        return ledgerRepo.findAllByTenantId(tenantId);
    }

    @Transactional(readOnly = true)
    public List<MfgSalesOrder> listSalesOrders(UUID tenantId) {
        return salesOrderRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional(readOnly = true)
    public List<MfgOrderSaga> listSagas(UUID tenantId) {
        return sagaRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional(readOnly = true)
    public List<MfgWorkOrder> listWorkOrders(UUID tenantId) {
        return workOrderRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    @Transactional(readOnly = true)
    public List<MfgFinishedGoodsLot> listFinishedGoodsLots(UUID tenantId) {
        return fgLotRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId);
    }

    // ─── Step 1–4: Submit Sales Order & Commercial Approval ─────────────────

    @Transactional
    public SagaOrderResult submitSalesOrder(UUID tenantId, UUID organizationId, String orderNumber,
                                            String customerName, UUID productId, long orderedQty,
                                            String idempotencyKey, UUID commercialWorkflowInstanceId,
                                            UUID actorId, String actorRole) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<MfgSalesOrder> existing = salesOrderRepo.findByTenantIdAndIdempotencyKey(tenantId, idempotencyKey.trim());
            if (existing.isPresent()) {
                MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, existing.get().getId())
                        .orElseThrow(() -> new ResourceNotFoundException("Saga not found for order"));
                return new SagaOrderResult(existing.get(), saga);
            }
        }

        MfgProduct product = productRepo.findByIdAndTenantId(productId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
        if (!"FINISHED_GOOD".equals(product.getProductType())) {
            throw new IllegalArgumentException("SalesOrder product must be FINISHED_GOOD.");
        }
        List<MfgBomItem> bom = bomRepo.findAllByTenantIdAndFinishedProductIdAndActiveTrueOrderByComponentProductIdAsc(tenantId, productId);
        if (bom.isEmpty()) {
            throw new IllegalStateException("Active BOM is required before submitting a manufacturing SalesOrder.");
        }

        MfgSalesOrder order = salesOrderRepo.save(new MfgSalesOrder(
                tenantId, organizationId, orderNumber, customerName, productId, orderedQty, idempotencyKey, actorId));
        String correlationId = "MFG-" + order.getId();
        MfgOrderSaga saga = new MfgOrderSaga(tenantId, order.getId(), correlationId, "AWAITING_COMMERCIAL_APPROVAL");
        if (commercialWorkflowInstanceId != null) {
            saga.attachWorkflowInstance(commercialWorkflowInstanceId);
        }
        saga = sagaRepo.save(saga);

        emitSagaOutbox(tenantId, order.getId(), saga.getId(), "SALES_ORDER_SUBMITTED", saga.getState(),
                "Order " + order.getOrderNumber() + " qty=" + orderedQty);
        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "MFG_SALES_ORDER", order.getId().toString(), "SUBMIT", "API", "qty=" + orderedQty);
        return new SagaOrderResult(order, saga);
    }

    @Transactional
    public MfgOrderSaga handleCommercialOutcome(UUID tenantId, UUID salesOrderId, String outcome, UUID actorId) {
        MfgSalesOrder order = salesOrderRepo.findByIdAndTenantId(salesOrderId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder not found: " + salesOrderId));
        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, salesOrderId)
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found for SalesOrder: " + salesOrderId));

        if (!"AWAITING_COMMERCIAL_APPROVAL".equals(saga.getState())) {
            return saga;
        }
        if ("REJECTED".equalsIgnoreCase(outcome) || "CANCELLED".equalsIgnoreCase(outcome)) {
            order.updateStatus("REJECTED");
            salesOrderRepo.save(order);
            saga.transitionTo("CANCELLED");
            sagaRepo.save(saga);
            emitSagaOutbox(tenantId, order.getId(), saga.getId(), "SALES_ORDER_REJECTED", saga.getState(), outcome);
            return saga;
        }
        return checkAndReserveOrRaisePr(tenantId, order, saga, actorId);
    }

    // ─── Step 4–8: BOM Stock Check, PR, Partial GRN, Atomic Reservation ─────

    @Transactional
    public MfgOrderSaga checkAndReserveOrRaisePr(UUID tenantId, MfgSalesOrder order, MfgOrderSaga saga, UUID actorId) {
        List<MfgBomItem> bom = bomRepo.findAllByTenantIdAndFinishedProductIdAndActiveTrueOrderByComponentProductIdAsc(
                tenantId, order.getProductId());

        // Deterministic ascending componentProductId lock order (CR-18 #3)
        Map<UUID, MfgInventoryLedger> lockedLedgers = new LinkedHashMap<>();
        Map<UUID, Long> requiredMap = new LinkedHashMap<>();
        List<MfgBomItem> shortages = new ArrayList<>();

        for (MfgBomItem item : bom) {
            long reqQty = Math.multiplyExact(item.getQtyPerUnit(), order.getOrderedQty());
            requiredMap.put(item.getComponentProductId(), reqQty);
            MfgInventoryLedger ledger = ledgerRepo.findByTenantIdAndProductIdForUpdate(tenantId, item.getComponentProductId())
                    .orElseGet(() -> ledgerRepo.save(new MfgInventoryLedger(tenantId, item.getComponentProductId(), 0L)));
            lockedLedgers.put(item.getComponentProductId(), ledger);
            if (ledger.getAvailableQty() < reqQty) {
                shortages.add(item);
            }
        }

        if (!shortages.isEmpty()) {
            List<MfgPurchaseRequisition> existingPrs = prRepo.findAllByTenantIdAndSagaId(tenantId, saga.getId());
            if (existingPrs.isEmpty()) {
                for (MfgBomItem item : shortages) {
                    long reqQty = requiredMap.get(item.getComponentProductId());
                    long avail = lockedLedgers.get(item.getComponentProductId()).getAvailableQty();
                    long shortageQty = reqQty - avail;
                    prRepo.save(new MfgPurchaseRequisition(
                            tenantId, order.getId(), saga.getId(), item.getComponentProductId(), shortageQty));
                }
            }
            order.updateStatus("AWAITING_PROCUREMENT");
            salesOrderRepo.save(order);
            saga.transitionTo("AWAITING_PROCUREMENT");
            saga = sagaRepo.save(saga);
            emitSagaOutbox(tenantId, order.getId(), saga.getId(), "PURCHASE_REQUISITION_RAISED", saga.getState(),
                    "Shortages=" + shortages.size());
            return saga;
        }

        Instant expiresAt = Instant.now().plus(24, ChronoUnit.HOURS);
        for (Map.Entry<UUID, Long> entry : requiredMap.entrySet()) {
            UUID compId = entry.getKey();
            long reqQty = entry.getValue();
            MfgInventoryLedger ledger = lockedLedgers.get(compId);
            ledger.reserve(reqQty);
            ledgerRepo.save(ledger);
            reservationRepo.save(new MfgStockReservation(
                    tenantId, order.getId(), saga.getId(), compId, reqQty, expiresAt));
        }

        order.updateStatus("MATERIALS_RESERVED");
        salesOrderRepo.save(order);
        saga.transitionTo("MATERIALS_RESERVED");
        saga = sagaRepo.save(saga);
        emitSagaOutbox(tenantId, order.getId(), saga.getId(), "MATERIALS_RESERVED", saga.getState(),
                "Reserved " + requiredMap.size() + " BOM components");
        return saga;
    }

    /**
     * CR-18 #1 (Partial Receipts) & #2 (Duplicate GRN rejection -> 409 Conflict).
     */
    @Transactional
    public MfgGoodsReceipt recordGoodsReceipt(UUID tenantId, UUID purchaseRequisitionId, long receivedQty,
                                              String receiptReferenceNo, String lotNumber, UUID actorId) {
        if (grnRepo.findByTenantIdAndReceiptReferenceNo(tenantId, receiptReferenceNo.trim()).isPresent()) {
            throw new IllegalStateException("Duplicate goods receipt reference: " + receiptReferenceNo);
        }
        MfgPurchaseRequisition pr = prRepo.findByIdAndTenantId(purchaseRequisitionId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequisition not found: " + purchaseRequisitionId));

        MfgGoodsReceipt grn = grnRepo.save(new MfgGoodsReceipt(
                tenantId, pr.getId(), pr.getProductId(), receivedQty, receiptReferenceNo, lotNumber, actorId));
        pr.recordReceipt(receivedQty);
        prRepo.save(pr);

        MfgInventoryLedger ledger = ledgerRepo.findByTenantIdAndProductIdForUpdate(tenantId, pr.getProductId())
                .orElseGet(() -> ledgerRepo.save(new MfgInventoryLedger(tenantId, pr.getProductId(), 0L)));
        ledger.creditAvailable(receivedQty);
        ledgerRepo.save(ledger);
        ledgerEntryRepo.save(new MfgInventoryLedgerEntry(
                tenantId, pr.getProductId(), "GOODS_RECEIPT", receivedQty, "GRN", grn.getId(), lotNumber, actorId));

        // Attempt automatic reservation if all BOM components now cover the SalesOrder
        MfgSalesOrder order = salesOrderRepo.findByIdAndTenantId(pr.getSalesOrderId(), tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder not found"));
        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, order.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));
        if ("AWAITING_PROCUREMENT".equals(saga.getState())) {
            checkAndReserveOrRaisePr(tenantId, order, saga, actorId);
        }
        return grn;
    }

    /**
     * CR-18 #5: Expire stale unconsumed reservations and release stock back to available.
     */
    @Transactional
    public int expireStaleReservations(UUID tenantId, Instant now) {
        List<MfgStockReservation> stale = reservationRepo.findAllByTenantIdAndStatusAndExpiresAtBefore(tenantId, "ACTIVE", now);
        Set<UUID> affectedSagas = new HashSet<>();
        for (MfgStockReservation res : stale) {
            long unconsumed = res.unconsumedQty();
            if (unconsumed > 0) {
                MfgInventoryLedger ledger = ledgerRepo.findByTenantIdAndProductIdForUpdate(tenantId, res.getProductId())
                        .orElseThrow(() -> new ResourceNotFoundException("Ledger not found"));
                ledger.releaseReserved(unconsumed);
                ledgerRepo.save(ledger);
            }
            res.markExpired();
            reservationRepo.save(res);
            affectedSagas.add(res.getSagaId());
        }
        for (UUID sagaId : affectedSagas) {
            sagaRepo.findById(sagaId).ifPresent(saga -> {
                if ("MATERIALS_RESERVED".equals(saga.getState())) {
                    saga.transitionTo("RESERVATION_EXPIRED");
                    sagaRepo.save(saga);
                    emitSagaOutbox(tenantId, saga.getSalesOrderId(), saga.getId(), "RESERVATION_EXPIRED",
                            saga.getState(), "Reservations expired");
                }
            });
        }
        return stale.size();
    }

    // ─── Step 9–14: Work Order, Batch Yield/Scrap/Rework, QC, Finished Goods ─

    @Transactional
    public MfgWorkOrder scheduleWorkOrder(UUID tenantId, UUID salesOrderId, UUID departmentId, UUID teamId,
                                          long targetQty, UUID actorId) {
        MfgSalesOrder order = salesOrderRepo.findByIdAndTenantId(salesOrderId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder not found: " + salesOrderId));
        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, salesOrderId)
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));
        if (!"MATERIALS_RESERVED".equals(saga.getState()) && !"PRODUCTION_SCHEDULED".equals(saga.getState())
                && !"IN_PRODUCTION".equals(saga.getState())) {
            throw new IllegalStateException("Cannot schedule work order in Saga state: " + saga.getState());
        }
        if (departmentId != null) {
            var dept = orgService.getDepartment(tenantId, departmentId);
            if (!"ACTIVE".equalsIgnoreCase(dept.getStatus().name())) {
                throw new IllegalStateException("Cannot assign new work order to archived department (OS-DEC-07).");
            }
        }
        MfgWorkOrder wo = workOrderRepo.save(new MfgWorkOrder(
                tenantId, order.getId(), saga.getId(), order.getProductId(), departmentId, teamId, targetQty, false, null));
        if ("MATERIALS_RESERVED".equals(saga.getState())) {
            saga.transitionTo("PRODUCTION_SCHEDULED");
            sagaRepo.save(saga);
        }
        emitSagaOutbox(tenantId, order.getId(), saga.getId(), "PRODUCTION_SCHEDULED", saga.getState(),
                "WorkOrder=" + wo.getId());
        return wo;
    }

    @Transactional
    public MfgWorkOrder startWorkOrder(UUID tenantId, UUID workOrderId) {
        MfgWorkOrder wo = workOrderRepo.findByIdAndTenantId(workOrderId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkOrder not found: " + workOrderId));
        wo.start();
        wo = workOrderRepo.save(wo);
        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, wo.getSalesOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));
        if ("PRODUCTION_SCHEDULED".equals(saga.getState())) {
            saga.transitionTo("IN_PRODUCTION");
            sagaRepo.save(saga);
        }
        return wo;
    }

    /**
     * CR-18 #6: Work order cancellation releases unconsumed reservations.
     */
    @Transactional
    public MfgWorkOrder cancelWorkOrder(UUID tenantId, UUID workOrderId) {
        MfgWorkOrder wo = workOrderRepo.findByIdAndTenantId(workOrderId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkOrder not found: " + workOrderId));
        wo.cancel();
        wo = workOrderRepo.save(wo);
        releaseActiveReservationsForSaga(tenantId, wo.getSagaId());
        return wo;
    }

    /**
     * CR-18 #7 (Partial Production), #8 (Yield invariant), #9 (Scrap writeoff), #10 (Rework).
     */
    @Transactional
    public MfgProductionBatch recordProductionBatch(UUID tenantId, UUID workOrderId, String batchNumber,
                                                    long inputQty, long goodQty, long scrapQty, long reworkQty,
                                                    UUID qcWorkflowInstanceId, UUID actorId) {
        MfgWorkOrder wo = workOrderRepo.findByIdAndTenantId(workOrderId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkOrder not found: " + workOrderId));
        if ("CANCELLED".equals(wo.getStatus()) || "COMPLETED".equals(wo.getStatus())) {
            throw new IllegalStateException("WorkOrder is not active: " + wo.getStatus());
        }

        // Consume active reservations proportionally once production begins
        consumeActiveReservationsForSaga(tenantId, wo.getSagaId(), actorId);

        MfgProductionBatch batch = new MfgProductionBatch(tenantId, wo.getId(), batchNumber, inputQty, goodQty, scrapQty, reworkQty);
        if (qcWorkflowInstanceId != null) {
            batch.attachQcWorkflow(qcWorkflowInstanceId);
        }
        batch = batchRepo.save(batch);

        if (scrapQty > 0) {
            ledgerEntryRepo.save(new MfgInventoryLedgerEntry(
                    tenantId, wo.getProductId(), "SCRAP_WRITEOFF", 0L, "PRODUCTION_BATCH", batch.getId(), batchNumber, actorId));
        }

        if (reworkQty > 0) {
            // CR-18 #10: child rework work order without re-reserving base components
            workOrderRepo.save(new MfgWorkOrder(
                    tenantId, wo.getSalesOrderId(), wo.getSagaId(), wo.getProductId(),
                    wo.getDepartmentId(), wo.getTeamId(), reworkQty, true, wo.getId()));
        }

        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, wo.getSalesOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));
        saga.transitionTo("AWAITING_QC");
        sagaRepo.save(saga);
        emitSagaOutbox(tenantId, wo.getSalesOrderId(), saga.getId(), "PRODUCTION_BATCH_COMPLETED", saga.getState(),
                "Batch=" + batch.getBatchNumber() + " good=" + goodQty + " scrap=" + scrapQty);
        return batch;
    }

    /**
     * CR-18 #11 (QC Inspection), #12 (Rejected goods quarantined), #13 (Finished goods credited only on PASS),
     * #14 (Lot & serial traceability).
     */
    @Transactional
    public MfgQcInspection recordQcInspection(UUID tenantId, UUID batchId, String outcome, String notes,
                                              String finishedLotNumber, String rawMaterialLotsJson, UUID actorId) {
        MfgProductionBatch batch = batchRepo.findByIdAndTenantId(batchId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("ProductionBatch not found: " + batchId));
        MfgWorkOrder wo = workOrderRepo.findByIdAndTenantId(batch.getWorkOrderId(), tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("WorkOrder not found: " + batch.getWorkOrderId()));
        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, wo.getSalesOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));

        String normalized = outcome.trim().toUpperCase();
        batch.markQcOutcome(normalized);
        batchRepo.save(batch);

        MfgQcInspection qc = qcRepo.save(new MfgQcInspection(
                tenantId, batch.getId(), wo.getId(), batch.getQcWorkflowInstanceId(),
                normalized, batch.getGoodQty(), notes, actorId));

        if ("PASS".equals(normalized)) {
            wo.addCompletedQty(batch.getGoodQty());
            workOrderRepo.save(wo);
            String lotNum = (finishedLotNumber == null || finishedLotNumber.isBlank())
                    ? "FG-" + batch.getBatchNumber() : finishedLotNumber.trim();
            fgLotRepo.save(new MfgFinishedGoodsLot(
                    tenantId, wo.getProductId(), wo.getId(), batch.getId(), qc.getId(),
                    lotNum, rawMaterialLotsJson, batch.getGoodQty()));
            saga.transitionTo("QC_PASSED");
            sagaRepo.save(saga);
            emitSagaOutbox(tenantId, wo.getSalesOrderId(), saga.getId(), "QUALITY_PASSED", saga.getState(),
                    "Lot=" + lotNum);
        } else if ("REWORK".equals(normalized)) {
            int count = saga.incrementReworkCount();
            if (count > saga.getMaxRework()) {
                saga.transitionTo("FAILED_QC_COMPENSATION");
                sagaRepo.save(saga);
                emitSagaOutbox(tenantId, wo.getSalesOrderId(), saga.getId(), "QUALITY_FAILED", saga.getState(),
                        "Max rework exceeded");
            } else {
                workOrderRepo.save(new MfgWorkOrder(
                        tenantId, wo.getSalesOrderId(), wo.getSagaId(), wo.getProductId(),
                        wo.getDepartmentId(), wo.getTeamId(), batch.getGoodQty(), true, wo.getId()));
                saga.transitionTo("REWORK_IN_PROGRESS");
                sagaRepo.save(saga);
                emitSagaOutbox(tenantId, wo.getSalesOrderId(), saga.getId(), "QUALITY_REWORK_REQUESTED", saga.getState(),
                        "Rework #" + count);
            }
        } else {
            saga.transitionTo("FAILED_QC_COMPENSATION");
            sagaRepo.save(saga);
            emitSagaOutbox(tenantId, wo.getSalesOrderId(), saga.getId(), "QUALITY_FAILED", saga.getState(),
                    "Batch quarantined: " + batch.getBatchNumber());
        }
        return qc;
    }

    // ─── Step 15–18: Partial Dispatch, Idempotency & Order Cancellation ─────

    @Transactional
    public MfgDispatchOrder dispatchOrder(UUID tenantId, UUID organizationId, UUID salesOrderId,
                                          UUID finishedGoodsLotId, long dispatchQty, String carrierRef,
                                          String dispatchIdempotencyKey, UUID actorId, String actorRole) {
        Optional<MfgDispatchOrder> existing = dispatchRepo.findByTenantIdAndDispatchIdempotencyKey(
                tenantId, dispatchIdempotencyKey.trim());
        if (existing.isPresent()) {
            return existing.get();
        }

        MfgSalesOrder order = salesOrderRepo.findByIdAndTenantId(salesOrderId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder not found: " + salesOrderId));
        MfgFinishedGoodsLot lot = fgLotRepo.findByIdAndTenantIdForUpdate(finishedGoodsLotId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("FinishedGoodsLot not found: " + finishedGoodsLotId));
        if (!"READY_FOR_DISPATCH".equals(lot.getStatus())) {
            throw new IllegalStateException("FinishedGoodsLot is not READY_FOR_DISPATCH: " + lot.getStatus());
        }

        lot.dispatch(dispatchQty);
        fgLotRepo.save(lot);
        order.recordDispatch(dispatchQty);
        salesOrderRepo.save(order);

        MfgDispatchOrder dispatch = dispatchRepo.save(new MfgDispatchOrder(
                tenantId, order.getId(), lot.getId(), dispatchQty, carrierRef, dispatchIdempotencyKey, actorId));

        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, order.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));
        saga.transitionTo("COMPLETED".equals(order.getStatus()) ? "COMPLETED" : "PARTIALLY_DISPATCHED");
        sagaRepo.save(saga);

        emitSagaOutbox(tenantId, order.getId(), saga.getId(),
                "COMPLETED".equals(order.getStatus()) ? "MANUFACTURING_ORDER_COMPLETED" : "ORDER_DISPATCHED",
                saga.getState(), "Dispatched=" + dispatchQty);
        auditService.recordTenantEvent(tenantId, organizationId, actorId, actorRole,
                "MFG_DISPATCH_ORDER", dispatch.getId().toString(), "DISPATCH", "API", "qty=" + dispatchQty);
        return dispatch;
    }

    /**
     * CR-18 #17: Customer order cancellation releases unconsumed reservations and cancels open workflows.
     */
    @Transactional
    public MfgOrderSaga cancelSalesOrder(UUID tenantId, UUID organizationId, UUID salesOrderId,
                                         String reason, UUID actorId, String actorRole) {
        MfgSalesOrder order = salesOrderRepo.findByIdAndTenantId(salesOrderId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder not found: " + salesOrderId));
        if ("COMPLETED".equals(order.getStatus())) {
            throw new IllegalStateException("Cannot cancel a COMPLETED sales order.");
        }
        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, salesOrderId)
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));

        releaseActiveReservationsForSaga(tenantId, saga.getId());
        for (MfgWorkOrder wo : workOrderRepo.findAllByTenantIdAndSagaId(tenantId, saga.getId())) {
            if (!"COMPLETED".equals(wo.getStatus()) && !"CANCELLED".equals(wo.getStatus())) {
                wo.cancel();
                workOrderRepo.save(wo);
            }
        }
        if (saga.getWorkflowInstanceId() != null) {
            try {
                workflowRuntimeService.cancelInstance(tenantId, organizationId, saga.getWorkflowInstanceId(),
                        actorId, Set.of(actorRole), "MFG_ORDER_CANCELLED",
                        reason != null ? reason : "Manufacturing order cancelled");
            } catch (IllegalStateException ignored) {
                // Workflow already terminal
            }
        }

        order.updateStatus("CANCELLED");
        salesOrderRepo.save(order);
        saga.transitionTo("CANCELLED");
        saga = sagaRepo.save(saga);
        emitSagaOutbox(tenantId, order.getId(), saga.getId(), "MANUFACTURING_ORDER_CANCELLED", saga.getState(), reason);
        return saga;
    }

    /**
     * CR-18 #18: Compensation failure dead-letter alert.
     */
    @Transactional
    public MfgOrderSaga markCompensationFailed(UUID tenantId, UUID salesOrderId, String error) {
        MfgOrderSaga saga = sagaRepo.findByTenantIdAndSalesOrderId(tenantId, salesOrderId)
                .orElseThrow(() -> new ResourceNotFoundException("Saga not found"));
        saga.markCompensationFailed(error);
        saga = sagaRepo.save(saga);
        emitSagaOutbox(tenantId, salesOrderId, saga.getId(), "COMPENSATION_FAILED", saga.getState(), error);
        return saga;
    }

    /**
     * CR-18 #19: Reconciliation check verifying Ledger Balance == SUM(Immutable Entries) and
     * SalesOrder.dispatchedQty == SUM(DispatchOrders.dispatchQty).
     */
    @Transactional(readOnly = true)
    public ReconciliationReport reconcile(UUID tenantId) {
        List<String> mismatches = new ArrayList<>();
        List<MfgInventoryLedger> ledgers = ledgerRepo.findAllByTenantId(tenantId);
        for (MfgInventoryLedger ledger : ledgers) {
            long sumEntries = ledgerEntryRepo.findAllByTenantIdAndProductIdOrderByCreatedAtAsc(tenantId, ledger.getProductId())
                    .stream().mapToLong(MfgInventoryLedgerEntry::getQtyDelta).sum();
            long balance = ledger.getAvailableQty() + ledger.getReservedQty();
            if (balance != sumEntries) {
                mismatches.add("Ledger mismatch for product " + ledger.getProductId() + ": balance=" + balance + " entries=" + sumEntries);
            }
        }
        for (MfgSalesOrder order : salesOrderRepo.findAllByTenantIdOrderByCreatedAtDesc(tenantId)) {
            long sumDispatches = dispatchRepo.findAllByTenantIdAndSalesOrderId(tenantId, order.getId())
                    .stream().mapToLong(MfgDispatchOrder::getDispatchQty).sum();
            if (order.getDispatchedQty() != sumDispatches) {
                mismatches.add("Dispatch mismatch for order " + order.getOrderNumber()
                        + ": order=" + order.getDispatchedQty() + " dispatches=" + sumDispatches);
            }
        }
        return new ReconciliationReport(mismatches.isEmpty(), ledgers.size(), mismatches);
    }

    /**
     * Read-only SKU and BOM inventory availability check (Business Operation Pilot R3).
     * Never acquires stock locks, mutates ledgers, creates reservations, or raises purchase requisitions.
     */
    @Transactional(readOnly = true)
    public InventoryAvailabilityResult checkInventoryAvailability(
            UUID tenantId, UUID productId, String sku, long requestedQty) {
        if (requestedQty < 1) {
            throw new IllegalArgumentException("requestedQty must be >= 1");
        }
        if (productId == null && (sku == null || sku.isBlank())) {
            throw new IllegalArgumentException("Either productId or sku is required");
        }

        MfgProduct product;
        if (productId != null) {
            product = productRepo.findByIdAndTenantId(productId, tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
            if (sku != null && !sku.isBlank() && !product.getSku().equalsIgnoreCase(sku.trim())) {
                throw new IllegalArgumentException("Provided sku does not match productId");
            }
        } else {
            String normalizedSku = sku.trim().toUpperCase(Locale.ROOT);
            product = productRepo.findByTenantIdAndSku(tenantId, normalizedSku)
                    .orElseThrow(() -> new ResourceNotFoundException("Product SKU not found: " + normalizedSku));
        }

        MfgInventoryLedger ledger = ledgerRepo.findByTenantIdAndProductId(tenantId, product.getId()).orElse(null);
        long availableQty = ledger != null ? ledger.getAvailableQty() : 0L;
        long reservedQty = ledger != null ? ledger.getReservedQty() : 0L;
        long reorderLevel = product.getReorderLevel();
        boolean lowStock = reorderLevel > 0L && availableQty <= reorderLevel;
        boolean sufficientDirect = product.isActive() && availableQty >= requestedQty;
        long shortageQty = Math.max(0L, requestedQty - availableQty);

        List<MfgBomItem> bom = bomRepo.findAllByTenantIdAndFinishedProductIdAndActiveTrueOrderByComponentProductIdAsc(
                tenantId, product.getId());
        List<BomComponentAvailability> components = new ArrayList<>(bom.size());
        boolean bomChecked = !bom.isEmpty();
        boolean allBomSufficient = true;

        for (MfgBomItem item : bom) {
            MfgProduct compProd = productRepo.findByIdAndTenantId(item.getComponentProductId(), tenantId)
                    .orElseThrow(() -> new ResourceNotFoundException("BOM component not found: " + item.getComponentProductId()));
            MfgInventoryLedger compLedger = ledgerRepo.findByTenantIdAndProductId(tenantId, compProd.getId()).orElse(null);
            long compAvail = compLedger != null ? compLedger.getAvailableQty() : 0L;
            long reqCompQty = Math.multiplyExact(item.getQtyPerUnit(), requestedQty);
            long compShortage = Math.max(0L, reqCompQty - compAvail);
            boolean compSufficient = compProd.isActive() && compAvail >= reqCompQty;
            if (!compSufficient) {
                allBomSufficient = false;
            }
            components.add(new BomComponentAvailability(
                    compProd.getId(),
                    compProd.getSku(),
                    compProd.getName(),
                    reqCompQty,
                    compAvail,
                    compShortage,
                    compSufficient
            ));
        }

        return new InventoryAvailabilityResult(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getProductType(),
                product.getUomCode(),
                product.isActive(),
                requestedQty,
                availableQty,
                reservedQty,
                reorderLevel,
                lowStock,
                sufficientDirect,
                shortageQty,
                bomChecked,
                bomChecked ? allBomSufficient : sufficientDirect,
                Collections.unmodifiableList(components)
        );
    }

    // ─── Internal Helpers ───────────────────────────────────────────────────

    private void releaseActiveReservationsForSaga(UUID tenantId, UUID sagaId) {
        List<MfgStockReservation> active = reservationRepo.findAllByTenantIdAndSagaIdAndStatus(tenantId, sagaId, "ACTIVE");
        active.sort(Comparator.comparing(MfgStockReservation::getProductId));
        for (MfgStockReservation res : active) {
            long unconsumed = res.unconsumedQty();
            if (unconsumed > 0) {
                MfgInventoryLedger ledger = ledgerRepo.findByTenantIdAndProductIdForUpdate(tenantId, res.getProductId())
                        .orElseThrow(() -> new ResourceNotFoundException("Ledger not found"));
                ledger.releaseReserved(unconsumed);
                ledgerRepo.save(ledger);
            }
            res.release();
            reservationRepo.save(res);
        }
    }

    private void consumeActiveReservationsForSaga(UUID tenantId, UUID sagaId, UUID actorId) {
        List<MfgStockReservation> active = reservationRepo.findAllByTenantIdAndSagaIdAndStatus(tenantId, sagaId, "ACTIVE");
        active.sort(Comparator.comparing(MfgStockReservation::getProductId));
        for (MfgStockReservation res : active) {
            long unconsumed = res.unconsumedQty();
            if (unconsumed > 0) {
                MfgInventoryLedger ledger = ledgerRepo.findByTenantIdAndProductIdForUpdate(tenantId, res.getProductId())
                        .orElseThrow(() -> new ResourceNotFoundException("Ledger not found"));
                ledger.consumeReserved(unconsumed);
                ledgerRepo.save(ledger);
                ledgerEntryRepo.save(new MfgInventoryLedgerEntry(
                        tenantId, res.getProductId(), "PRODUCTION_ISSUE", -unconsumed,
                        "SAGA_RESERVATION", res.getId(), null, actorId));
            }
            res.consumeAll();
            reservationRepo.save(res);
        }
    }

    private void emitSagaOutbox(UUID tenantId, UUID salesOrderId, UUID sagaId, String eventType, String state, String detail) {
        String safeDetail = detail == null ? "" : detail.replace("\"", "'");
        String payload = "{\"salesOrderId\":\"" + salesOrderId
                + "\",\"sagaId\":\"" + sagaId
                + "\",\"state\":\"" + state
                + "\",\"detail\":\"" + safeDetail + "\"}";
        notificationService.recordOutboxEvent(tenantId, ManufacturingOrderEvent.AGGREGATE_TYPE, salesOrderId, eventType, payload);
    }

    public record SagaOrderResult(MfgSalesOrder order, MfgOrderSaga saga) {}
    public record ReconciliationReport(boolean balanced, int ledgerCount, List<String> mismatches) {}
    public record BomComponentAvailability(
            UUID componentProductId,
            String componentSku,
            String componentName,
            long requiredQty,
            long availableQty,
            long shortageQty,
            boolean sufficient
    ) {}
    public record InventoryAvailabilityResult(
            UUID productId,
            String sku,
            String name,
            String productType,
            String uomCode,
            boolean active,
            long requestedQty,
            long availableQty,
            long reservedQty,
            long reorderLevel,
            boolean lowStock,
            boolean sufficientDirect,
            long shortageQty,
            boolean bomComponentsChecked,
            boolean allBomComponentsSufficient,
            List<BomComponentAvailability> components
    ) {}
}
