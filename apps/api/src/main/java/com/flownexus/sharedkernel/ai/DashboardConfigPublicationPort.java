package com.flownexus.sharedkernel.ai;

import java.util.List;
import java.util.UUID;

/**
 * Generic publication port for AI-proposed dashboard layouts (CR-10 / ARCH-DEC-04).
 * Decouples ai-configurator from dashboard-engine concrete internals.
 */
public interface DashboardConfigPublicationPort {

    record WidgetSpec(String widgetType, String title, int positionOrder) {}

    record DashboardConfigProposalPayload(
            String dashboardName,
            List<WidgetSpec> widgets
    ) {}

    void publish(UUID tenantId, UUID organizationId, UUID actorId, DashboardConfigProposalPayload payload);
}
