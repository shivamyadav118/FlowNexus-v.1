package com.flownexus.modules.dashboards.application;

import com.flownexus.sharedkernel.ai.DashboardConfigPublicationPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Superseded by DashboardEngineService in P-3.
 */
@Deprecated
public class DashboardConfigPublicationAdapter implements DashboardConfigPublicationPort {

    private static final Logger log = LoggerFactory.getLogger(DashboardConfigPublicationAdapter.class);

    @Override
    public void publish(UUID tenantId, UUID organizationId, UUID actorId, DashboardConfigProposalPayload payload) {
        log.info("Validated AI dashboard proposal '{}' ({} widgets) accepted for tenantId={} (full widget persistence activates in P-3)",
                payload.dashboardName(), payload.widgets() == null ? 0 : payload.widgets().size(), tenantId);
    }
}
