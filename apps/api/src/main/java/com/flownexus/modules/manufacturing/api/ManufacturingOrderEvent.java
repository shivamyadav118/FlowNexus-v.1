package com.flownexus.modules.manufacturing.api;

import java.util.UUID;

/**
 * Domain event contract owned by manufacturing (CR-08).
 */
public record ManufacturingOrderEvent(
        UUID tenantId,
        UUID salesOrderId,
        UUID sagaId,
        String eventType,
        String state,
        String detail
) {
    public static final String AGGREGATE_TYPE = "MFG_SALES_ORDER";
}
