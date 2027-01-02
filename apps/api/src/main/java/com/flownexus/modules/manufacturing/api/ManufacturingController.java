package com.flownexus.modules.manufacturing.api;

import com.flownexus.modules.manufacturing.application.ManufacturingService;
import com.flownexus.modules.manufacturing.domain.*;
import com.flownexus.sharedkernel.security.RoleConstants;
import com.flownexus.sharedkernel.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/manufacturing")
public class ManufacturingController {

    private final ManufacturingService service;

    public ManufacturingController(ManufacturingService service) {
        this.service = service;
    }

    @GetMapping("/products")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<ProductDto> listProducts() {
        return service.listProducts(TenantContext.requireTenantId()).stream().map(ProductDto::from).toList();
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public ProductDto createProduct(@Valid @RequestBody CreateProductRequest req) {
        UUID tenantId = TenantContext.requireTenantId();
        service.createUom(tenantId, req.uomCode(), req.uomCode());
        long reorder = req.reorderLevel() != null ? req.reorderLevel() : 0L;
        return ProductDto.from(service.createProduct(tenantId, req.sku(), req.name(), req.productType(), req.uomCode(), reorder));
    }

    @PutMapping("/products/{id}")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public ProductDto updateProduct(@PathVariable UUID id, @Valid @RequestBody UpdateProductRequest req) {
        return ProductDto.from(service.updateProduct(
                TenantContext.requireTenantId(), id, req.name(), req.reorderLevel(), req.active()));
    }

    @PostMapping("/boms")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public BomItemDto addBomItem(@Valid @RequestBody CreateBomItemRequest req) {
        return BomItemDto.from(service.addBomItem(
                TenantContext.requireTenantId(), req.finishedProductId(), req.componentProductId(),
                req.qtyPerUnit(), req.version() != null ? req.version() : 1));
    }

    @GetMapping("/inventory")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<InventoryDto> listInventory() {
        UUID tenantId = TenantContext.requireTenantId();
        Map<UUID, Long> reorderByProduct = service.listProducts(tenantId).stream()
                .collect(Collectors.toMap(MfgProduct::getId, MfgProduct::getReorderLevel));
        return service.listInventory(tenantId).stream()
                .map(l -> InventoryDto.from(l, reorderByProduct.getOrDefault(l.getProductId(), 0L)))
                .toList();
    }

    @PostMapping("/inventory/seed")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public InventoryDto seedStock(@Valid @RequestBody SeedStockRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        var ledger = service.seedStock(
                principal.tenantId(), req.productId(), req.qty(), req.referenceNo(), principal.actorId());
        long reorderLevel = service.listProducts(principal.tenantId()).stream()
                .filter(p -> p.getId().equals(req.productId()))
                .mapToLong(MfgProduct::getReorderLevel)
                .findFirst()
                .orElse(0L);
        return InventoryDto.from(ledger, reorderLevel);
    }

    @GetMapping("/sales-orders")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<SalesOrderDto> listSalesOrders() {
        return service.listSalesOrders(TenantContext.requireTenantId()).stream().map(SalesOrderDto::from).toList();
    }

    @GetMapping("/sagas")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<SagaDto> listSagas() {
        return service.listSagas(TenantContext.requireTenantId()).stream().map(SagaDto::from).toList();
    }

    @PostMapping("/sales-orders")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public SalesOrderSagaResponse submitSalesOrder(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SubmitSalesOrderRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        var result = service.submitSalesOrder(
                principal.tenantId(), principal.organizationId(), req.orderNumber(), req.customerName(),
                req.productId(), req.orderedQty(), idempotencyKey, req.commercialWorkflowInstanceId(),
                principal.actorId(), RoleConstants.TENANT_ORG_ADMIN);
        return new SalesOrderSagaResponse(SalesOrderDto.from(result.order()), SagaDto.from(result.saga()));
    }

    @PostMapping("/sales-orders/{id}/commercial-outcome")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public SagaDto commercialOutcome(@PathVariable UUID id, @Valid @RequestBody OutcomeRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return SagaDto.from(service.handleCommercialOutcome(principal.tenantId(), id, req.outcome(), principal.actorId()));
    }

    @PostMapping("/sales-orders/{id}/cancel")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public SagaDto cancelSalesOrder(@PathVariable UUID id, @RequestBody(required = false) CancelOrderRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return SagaDto.from(service.cancelSalesOrder(
                principal.tenantId(), principal.organizationId(), id,
                req != null ? req.reason() : "Cancelled", principal.actorId(), RoleConstants.TENANT_ORG_ADMIN));
    }

    @PostMapping("/goods-receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public GoodsReceiptDto recordGoodsReceipt(@Valid @RequestBody GoodsReceiptRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return GoodsReceiptDto.from(service.recordGoodsReceipt(
                principal.tenantId(), req.purchaseRequisitionId(), req.receivedQty(),
                req.receiptReferenceNo(), req.lotNumber(), principal.actorId()));
    }

    @GetMapping("/work-orders")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<WorkOrderDto> listWorkOrders() {
        return service.listWorkOrders(TenantContext.requireTenantId()).stream().map(WorkOrderDto::from).toList();
    }

    @PostMapping("/work-orders")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public WorkOrderDto scheduleWorkOrder(@Valid @RequestBody ScheduleWorkOrderRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return WorkOrderDto.from(service.scheduleWorkOrder(
                principal.tenantId(), req.salesOrderId(), req.departmentId(), req.teamId(),
                req.targetQty(), principal.actorId()));
    }

    @PostMapping("/work-orders/{id}/start")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public WorkOrderDto startWorkOrder(@PathVariable UUID id) {
        return WorkOrderDto.from(service.startWorkOrder(TenantContext.requireTenantId(), id));
    }

    @PostMapping("/work-orders/{id}/cancel")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public WorkOrderDto cancelWorkOrder(@PathVariable UUID id) {
        return WorkOrderDto.from(service.cancelWorkOrder(TenantContext.requireTenantId(), id));
    }

    @PostMapping("/work-orders/{id}/batches")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public BatchDto recordBatch(@PathVariable UUID id, @Valid @RequestBody RecordBatchRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return BatchDto.from(service.recordProductionBatch(
                principal.tenantId(), id, req.batchNumber(), req.inputQty(), req.goodQty(),
                req.scrapQty(), req.reworkQty(), req.qcWorkflowInstanceId(), principal.actorId()));
    }

    @PostMapping("/batches/{id}/qc")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public QcDto recordQc(@PathVariable UUID id, @Valid @RequestBody RecordQcRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return QcDto.from(service.recordQcInspection(
                principal.tenantId(), id, req.outcome(), req.notes(),
                req.finishedLotNumber(), req.rawMaterialLotsJson(), principal.actorId()));
    }

    @GetMapping("/finished-goods-lots")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public List<FinishedGoodsLotDto> listFinishedGoodsLots() {
        return service.listFinishedGoodsLots(TenantContext.requireTenantId()).stream().map(FinishedGoodsLotDto::from).toList();
    }

    @PostMapping("/dispatches")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "')")
    public DispatchDto dispatchOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody DispatchRequest req) {
        var principal = TenantContext.requireTenantPrincipal();
        return DispatchDto.from(service.dispatchOrder(
                principal.tenantId(), principal.organizationId(), req.salesOrderId(),
                req.finishedGoodsLotId(), req.dispatchQty(), req.carrierRef(),
                idempotencyKey, principal.actorId(), RoleConstants.TENANT_ORG_ADMIN));
    }

    @GetMapping("/reconcile")
    @PreAuthorize("hasAuthority('" + RoleConstants.SCOPE_TENANT + "') and hasAuthority('" + RoleConstants.TENANT_ORG_ADMIN + "')")
    public ManufacturingService.ReconciliationReport reconcile() {
        return service.reconcile(TenantContext.requireTenantId());
    }

    // ─── DTOs ───────────────────────────────────────────────────────────────

    public record CreateProductRequest(@NotBlank String sku, @NotBlank String name, @NotBlank String productType, @NotBlank String uomCode, @Min(0) Long reorderLevel) {}
    public record UpdateProductRequest(String name, @Min(0) Long reorderLevel, Boolean active) {}
    public record CreateBomItemRequest(@NotNull UUID finishedProductId, @NotNull UUID componentProductId, @Min(1) long qtyPerUnit, Integer version) {}
    public record SeedStockRequest(@NotNull UUID productId, @Min(1) long qty, String referenceNo) {}
    public record SubmitSalesOrderRequest(@NotBlank String orderNumber, @NotBlank String customerName, @NotNull UUID productId, @Min(1) long orderedQty, UUID commercialWorkflowInstanceId) {}
    public record OutcomeRequest(@NotBlank String outcome) {}
    public record CancelOrderRequest(String reason) {}
    public record GoodsReceiptRequest(@NotNull UUID purchaseRequisitionId, @Min(1) long receivedQty, @NotBlank String receiptReferenceNo, String lotNumber) {}
    public record ScheduleWorkOrderRequest(@NotNull UUID salesOrderId, UUID departmentId, UUID teamId, @Min(1) long targetQty) {}
    public record RecordBatchRequest(@NotBlank String batchNumber, @Min(1) long inputQty, @Min(0) long goodQty, @Min(0) long scrapQty, @Min(0) long reworkQty, UUID qcWorkflowInstanceId) {}
    public record RecordQcRequest(@NotBlank String outcome, String notes, String finishedLotNumber, String rawMaterialLotsJson) {}
    public record DispatchRequest(@NotNull UUID salesOrderId, @NotNull UUID finishedGoodsLotId, @Min(1) long dispatchQty, String carrierRef) {}

    public record ProductDto(UUID id, String sku, String name, String productType, String uomCode, long reorderLevel, boolean active) {
        static ProductDto from(MfgProduct p) { return new ProductDto(p.getId(), p.getSku(), p.getName(), p.getProductType(), p.getUomCode(), p.getReorderLevel(), p.isActive()); }
    }
    public record BomItemDto(UUID id, UUID finishedProductId, UUID componentProductId, long qtyPerUnit, int version) {
        static BomItemDto from(MfgBomItem b) { return new BomItemDto(b.getId(), b.getFinishedProductId(), b.getComponentProductId(), b.getQtyPerUnit(), b.getVersion()); }
    }
    public record InventoryDto(UUID id, UUID productId, long availableQty, long reservedQty, long reorderLevel, boolean lowStock) {
        static InventoryDto from(MfgInventoryLedger l, long reorderLevel) {
            boolean lowStock = reorderLevel > 0L && l.getAvailableQty() <= reorderLevel;
            return new InventoryDto(l.getId(), l.getProductId(), l.getAvailableQty(), l.getReservedQty(), reorderLevel, lowStock);
        }
    }
    public record SalesOrderDto(UUID id, String orderNumber, String customerName, UUID productId, long orderedQty, long dispatchedQty, String status, Instant createdAt) {
        static SalesOrderDto from(MfgSalesOrder o) { return new SalesOrderDto(o.getId(), o.getOrderNumber(), o.getCustomerName(), o.getProductId(), o.getOrderedQty(), o.getDispatchedQty(), o.getStatus(), o.getCreatedAt()); }
    }
    public record SagaDto(UUID id, UUID salesOrderId, String correlationId, UUID workflowInstanceId, String state, int reworkCount, Instant updatedAt) {
        static SagaDto from(MfgOrderSaga s) { return new SagaDto(s.getId(), s.getSalesOrderId(), s.getCorrelationId(), s.getWorkflowInstanceId(), s.getState(), s.getReworkCount(), s.getUpdatedAt()); }
    }
    public record SalesOrderSagaResponse(SalesOrderDto order, SagaDto saga) {}
    public record GoodsReceiptDto(UUID id, UUID purchaseRequisitionId, UUID productId, long receivedQty, String receiptReferenceNo) {
        static GoodsReceiptDto from(MfgGoodsReceipt g) { return new GoodsReceiptDto(g.getId(), g.getPurchaseRequisitionId(), g.getProductId(), g.getReceivedQty(), g.getReceiptReferenceNo()); }
    }
    public record WorkOrderDto(UUID id, UUID salesOrderId, UUID productId, long targetQty, long completedQty, String status, boolean rework) {
        static WorkOrderDto from(MfgWorkOrder w) { return new WorkOrderDto(w.getId(), w.getSalesOrderId(), w.getProductId(), w.getTargetQty(), w.getCompletedQty(), w.getStatus(), w.isRework()); }
    }
    public record BatchDto(UUID id, UUID workOrderId, String batchNumber, long inputQty, long goodQty, long scrapQty, long reworkQty, String status) {
        static BatchDto from(MfgProductionBatch b) { return new BatchDto(b.getId(), b.getWorkOrderId(), b.getBatchNumber(), b.getInputQty(), b.getGoodQty(), b.getScrapQty(), b.getReworkQty(), b.getStatus()); }
    }
    public record QcDto(UUID id, UUID batchId, String outcome, long inspectedQty, Instant createdAt) {
        static QcDto from(MfgQcInspection q) { return new QcDto(q.getId(), q.getBatchId(), q.getOutcome(), q.getInspectedQty(), q.getCreatedAt()); }
    }
    public record FinishedGoodsLotDto(UUID id, UUID productId, String lotNumber, long availableQty, long dispatchedQty, String status) {
        static FinishedGoodsLotDto from(MfgFinishedGoodsLot f) { return new FinishedGoodsLotDto(f.getId(), f.getProductId(), f.getLotNumber(), f.getAvailableQty(), f.getDispatchedQty(), f.getStatus()); }
    }
    public record DispatchDto(UUID id, UUID salesOrderId, UUID finishedGoodsLotId, long dispatchQty, String carrierRef, String status) {
        static DispatchDto from(MfgDispatchOrder d) { return new DispatchDto(d.getId(), d.getSalesOrderId(), d.getFinishedGoodsLotId(), d.getDispatchQty(), d.getCarrierRef(), d.getStatus()); }
    }
}
