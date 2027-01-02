package com.flownexus.modules.manufacturing.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.sharedkernel.operations.*;
import com.flownexus.sharedkernel.security.ScopeType;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Pilot Business Operation Handler (R3):
 * Read-only manufacturing inventory and BOM availability check backed by ManufacturingService.
 * Uses Jackson ObjectMapper locally while keeping sharedkernel.operations framework-independent.
 */
@Component
public class MfgInventoryAvailabilityHandler implements BusinessOperationHandler {

    public static final String OPERATION_CODE = "MFG_INVENTORY_AVAILABILITY_CHECK";
    public static final String REQUIRED_PERMISSION = "MFG_INVENTORY_READ";

    private static final BusinessOperationDescriptor DESCRIPTOR = new BusinessOperationDescriptor(
            OPERATION_CODE,
            "manufacturing",
            "Check Manufacturing Inventory Availability",
            "Checks SKU stock ledger quantities, reorder threshold status, and optional active BOM component shortages without reserving inventory.",
            1,
            new OperationContractSchema(
                    1,
                    List.of(
                            OperationFieldRule.uuidField("productId", false, "Product UUID within current tenant"),
                            OperationFieldRule.stringField("sku", false, "Product SKU code within current tenant", 1, 64, "^[A-Za-z0-9_-]+$"),
                            OperationFieldRule.integerField("requestedQty", true, "Quantity requested to verify availability", 1L, 10_000_000L)
                    ),
                    List.of(List.of("productId", "sku")),
                    false
            ),
            new OperationContractSchema(
                    1,
                    List.of(
                            OperationFieldRule.uuidField("productId", true, "Product UUID"),
                            OperationFieldRule.stringField("sku", true, "Product SKU", 1, 64, null),
                            OperationFieldRule.stringField("name", true, "Product name", 1, 200, null),
                            OperationFieldRule.stringField("productType", true, "Product type", 1, 32, null),
                            OperationFieldRule.stringField("uomCode", true, "Unit of measure code", 1, 32, null),
                            OperationFieldRule.boolField("active", true, "Whether SKU is active"),
                            OperationFieldRule.integerField("requestedQty", true, "Requested quantity", 1L, 10_000_000L),
                            OperationFieldRule.integerField("availableQty", true, "Currently available stock", 0L, Long.MAX_VALUE),
                            OperationFieldRule.integerField("reservedQty", true, "Currently reserved stock", 0L, Long.MAX_VALUE),
                            OperationFieldRule.integerField("reorderLevel", true, "Configured SKU reorder threshold", 0L, Long.MAX_VALUE),
                            OperationFieldRule.boolField("lowStock", true, "True when reorderLevel > 0 and availableQty <= reorderLevel"),
                            OperationFieldRule.boolField("sufficientDirect", true, "True if SKU is active and availableQty >= requestedQty"),
                            OperationFieldRule.integerField("shortageQty", true, "Direct shortage quantity", 0L, Long.MAX_VALUE),
                            OperationFieldRule.boolField("bomComponentsChecked", true, "True when finished-good active BOM items were evaluated"),
                            OperationFieldRule.boolField("allBomComponentsSufficient", true, "True when all evaluated BOM components have sufficient stock"),
                            OperationFieldRule.arrayField("components", true, "Per-component BOM availability breakdown")
                    ),
                    List.of(),
                    false
            ),
            Set.of(ScopeType.ORGANIZATION),
            REQUIRED_PERMISSION,
            OperationExecutionMode.READ_ONLY,
            ApprovalRequirement.NONE,
            IdempotencyPolicy.NONE,
            AuditPolicy.ALWAYS,
            List.of("VALIDATION_ERROR", "NOT_FOUND"),
            null
    );

    private final ManufacturingService manufacturingService;
    private final ObjectMapper objectMapper;

    public MfgInventoryAvailabilityHandler(ManufacturingService manufacturingService, ObjectMapper objectMapper) {
        this.manufacturingService = manufacturingService;
        this.objectMapper = objectMapper;
    }

    @Override
    public BusinessOperationDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public OperationExecutionResult execute(OperationExecutionContext context) {
        AvailabilityInput input = objectMapper.convertValue(context.input(), AvailabilityInput.class);
        ManufacturingService.InventoryAvailabilityResult res = manufacturingService.checkInventoryAvailability(
                context.tenantId(),
                input.productId(),
                input.sku(),
                input.requestedQty()
        );

        List<Map<String, Object>> componentMaps = res.components().stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("componentProductId", c.componentProductId().toString());
            m.put("componentSku", c.componentSku());
            m.put("componentName", c.componentName());
            m.put("requiredQty", c.requiredQty());
            m.put("availableQty", c.availableQty());
            m.put("shortageQty", c.shortageQty());
            m.put("sufficient", c.sufficient());
            return Collections.unmodifiableMap(m);
        }).toList();

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("productId", res.productId().toString());
        output.put("sku", res.sku());
        output.put("name", res.name());
        output.put("productType", res.productType());
        output.put("uomCode", res.uomCode());
        output.put("active", res.active());
        output.put("requestedQty", res.requestedQty());
        output.put("availableQty", res.availableQty());
        output.put("reservedQty", res.reservedQty());
        output.put("reorderLevel", res.reorderLevel());
        output.put("lowStock", res.lowStock());
        output.put("sufficientDirect", res.sufficientDirect());
        output.put("shortageQty", res.shortageQty());
        output.put("bomComponentsChecked", res.bomComponentsChecked());
        output.put("allBomComponentsSufficient", res.allBomComponentsSufficient());
        output.put("components", componentMaps);
        return OperationExecutionResult.ok(output);
    }

    private record AvailabilityInput(UUID productId, String sku, long requestedQty) {}
}
