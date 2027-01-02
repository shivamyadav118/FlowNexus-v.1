package com.flownexus.modules.manufacturing.application;

import com.flownexus.modules.dashboardengine.spi.DashboardWidgetDataProvider;
import com.flownexus.modules.manufacturing.domain.MfgDispatchOrder;
import com.flownexus.modules.manufacturing.infrastructure.MfgDispatchOrderRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgOrderSagaRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgProductionBatchRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgSalesOrderRepository;
import com.flownexus.modules.manufacturing.infrastructure.MfgWorkOrderRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Read-only DashboardWidgetDataProvider adapter owned by manufacturing (CR-09 / CR-13 / P-4).
 */
@Component
public class MfgWidgetAdapter implements DashboardWidgetDataProvider {

    private final MfgSalesOrderRepository salesOrderRepo;
    private final MfgWorkOrderRepository workOrderRepo;
    private final MfgProductionBatchRepository batchRepo;
    private final MfgDispatchOrderRepository dispatchRepo;
    private final MfgOrderSagaRepository sagaRepo;

    public MfgWidgetAdapter(
            MfgSalesOrderRepository salesOrderRepo,
            MfgWorkOrderRepository workOrderRepo,
            MfgProductionBatchRepository batchRepo,
            MfgDispatchOrderRepository dispatchRepo,
            MfgOrderSagaRepository sagaRepo) {
        this.salesOrderRepo = salesOrderRepo;
        this.workOrderRepo = workOrderRepo;
        this.batchRepo = batchRepo;
        this.dispatchRepo = dispatchRepo;
        this.sagaRepo = sagaRepo;
    }

    @Override
    public String supportedWidgetType() {
        return "MFG_OPERATIONS_KPI";
    }

    @Override
    @Transactional(readOnly = true)
    public WidgetDataResponse queryWidgetData(WidgetQueryContext context) {
        long activeSalesOrders = salesOrderRepo.countByTenantIdAndStatusNotIn(
                context.tenantId(), List.of("COMPLETED", "CANCELLED", "REJECTED"));
        long activeWorkOrders = workOrderRepo.countByTenantIdAndStatusIn(
                context.tenantId(), List.of("SCHEDULED", "IN_PROGRESS"));
        long awaitingQcBatches = batchRepo.countByTenantIdAndStatus(context.tenantId(), "AWAITING_QC");
        long dispatchedUnits = dispatchRepo.findAllByTenantId(context.tenantId()).stream()
                .mapToLong(MfgDispatchOrder::getDispatchQty).sum();
        long openSagas = sagaRepo.countByTenantIdAndStateNotIn(
                context.tenantId(), List.of("COMPLETED", "CANCELLED"));

        return new WidgetDataResponse(
                supportedWidgetType(),
                Map.of(
                        "activeSalesOrders", activeSalesOrders,
                        "activeWorkOrders", activeWorkOrders,
                        "awaitingQcBatches", awaitingQcBatches,
                        "dispatchedUnits", dispatchedUnits,
                        "openSagas", openSagas
                ),
                activeSalesOrders,
                context.page(),
                context.size()
        );
    }
}
