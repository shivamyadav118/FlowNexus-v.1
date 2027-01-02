package com.flownexus.modules.workflowruntime.api;

import java.util.UUID;

/**
 * Domain event owned by workflowruntime (CR-08) emitted via Transactional Outbox
 * when a workflow instance reaches a terminal or outcome state.
 */
public record WorkflowOutcomeEvent(
        UUID tenantId,
        UUID instanceId,
        String outcome,
        String detail
) {
    public static final String AGGREGATE_TYPE = "WORKFLOW_INSTANCE";
    public static final String EVENT_TYPE = "WORKFLOW_OUTCOME";
}
