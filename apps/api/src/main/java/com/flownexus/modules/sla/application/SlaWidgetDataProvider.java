package com.flownexus.modules.sla.application;

import com.flownexus.modules.dashboardengine.spi.DashboardWidgetDataProvider;
import com.flownexus.modules.sla.domain.SlaStatus;
import com.flownexus.modules.sla.infrastructure.SlaTrackerRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Component
public class SlaWidgetDataProvider implements DashboardWidgetDataProvider {

    private final SlaTrackerRepository trackerRepo;

    public SlaWidgetDataProvider(SlaTrackerRepository trackerRepo) {
        this.trackerRepo = trackerRepo;
    }

    @Override
    public String supportedWidgetType() {
        return "SLA_COMPLIANCE_KPI";
    }

    @Override
    @Transactional(readOnly = true)
    public WidgetDataResponse queryWidgetData(WidgetQueryContext context) {
        var trackers = trackerRepo.findAllByTenantId(context.tenantId());
        long active = trackers.stream().filter(t -> t.getStatus() == SlaStatus.ACTIVE).count();
        long breached = trackers.stream().filter(t -> t.getStatus() == SlaStatus.BREACHED).count();
        long completed = trackers.stream().filter(t -> t.getStatus() == SlaStatus.COMPLETED).count();

        return new WidgetDataResponse(
                supportedWidgetType(),
                Map.of(
                        "totalTrackers", trackers.size(),
                        "active", active,
                        "breached", breached,
                        "completed", completed
                ),
                trackers.size(),
                context.page(),
                context.size()
        );
    }
}
