package com.flownexus.modules.workflowruntime.application;

import com.flownexus.modules.dashboardengine.spi.DashboardWidgetDataProvider;
import com.flownexus.modules.workflowruntime.domain.InstanceStatus;
import com.flownexus.modules.workflowruntime.infrastructure.WorkflowInstanceRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Component
public class WorkflowWidgetDataProvider implements DashboardWidgetDataProvider {

    private final WorkflowInstanceRepository instanceRepo;

    public WorkflowWidgetDataProvider(WorkflowInstanceRepository instanceRepo) {
        this.instanceRepo = instanceRepo;
    }

    @Override
    public String supportedWidgetType() {
        return "WORKFLOW_KPI";
    }

    @Override
    @Transactional(readOnly = true)
    public WidgetDataResponse queryWidgetData(WidgetQueryContext context) {
        var all = instanceRepo.findAllByTenantId(context.tenantId());
        long inProgress = all.stream().filter(i -> i.getStatus() == InstanceStatus.IN_PROGRESS).count();
        long completed = all.stream().filter(i -> i.getStatus() == InstanceStatus.COMPLETED).count();
        long rejected = all.stream().filter(i -> i.getStatus() == InstanceStatus.REJECTED).count();

        return new WidgetDataResponse(
                supportedWidgetType(),
                Map.of(
                        "totalInstances", all.size(),
                        "inProgress", inProgress,
                        "completed", completed,
                        "rejected", rejected
                ),
                all.size(),
                context.page(),
                context.size()
        );
    }
}
