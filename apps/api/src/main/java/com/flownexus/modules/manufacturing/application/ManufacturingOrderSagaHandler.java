package com.flownexus.modules.manufacturing.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.manufacturing.domain.MfgOrderSaga;
import com.flownexus.modules.manufacturing.infrastructure.MfgOrderSagaRepository;
import com.flownexus.modules.notifications.application.OutboxConsumerDeduplicationService;
import com.flownexus.modules.workflowruntime.api.WorkflowOutcomeEvent;
import com.flownexus.sharedkernel.outbox.OutboxEnvelope;
import com.flownexus.sharedkernel.outbox.OutboxEventHandler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Outbox consumer for WorkflowOutcomeEvent (CR-01 / CR-15 / CR-16 / SAGA-DEC-01).
 * Uses transactional consumer deduplication so redeliveries are idempotently ignored.
 */
@Component
public class ManufacturingOrderSagaHandler implements OutboxEventHandler {

    private static final String CONSUMER_NAME = "ManufacturingOrderSagaHandler";
    private static final UUID SYSTEM_ACTOR_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final OutboxConsumerDeduplicationService dedupService;
    private final MfgOrderSagaRepository sagaRepo;
    private final ManufacturingService manufacturingService;
    private final ObjectMapper objectMapper;

    public ManufacturingOrderSagaHandler(
            OutboxConsumerDeduplicationService dedupService,
            MfgOrderSagaRepository sagaRepo,
            ManufacturingService manufacturingService,
            ObjectMapper objectMapper) {
        this.dedupService = dedupService;
        this.sagaRepo = sagaRepo;
        this.manufacturingService = manufacturingService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean supports(String eventType, String aggregateType) {
        return WorkflowOutcomeEvent.EVENT_TYPE.equals(eventType)
                && WorkflowOutcomeEvent.AGGREGATE_TYPE.equals(aggregateType);
    }

    @Override
    @Transactional
    public void handle(OutboxEnvelope envelope) {
        if (!dedupService.tryAcquire(envelope.tenantId(), envelope.eventId(), CONSUMER_NAME)) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(envelope.payloadJson());
            UUID instanceId = UUID.fromString(node.get("instanceId").asText());
            String outcome = node.get("outcome").asText();

            Optional<MfgOrderSaga> sagaOpt = sagaRepo.findByTenantIdAndWorkflowInstanceId(envelope.tenantId(), instanceId);
            if (sagaOpt.isPresent()) {
                MfgOrderSaga saga = sagaOpt.get();
                if ("AWAITING_COMMERCIAL_APPROVAL".equals(saga.getState())) {
                    manufacturingService.handleCommercialOutcome(envelope.tenantId(), saga.getSalesOrderId(), outcome, SYSTEM_ACTOR_ID);
                }
            }
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to process WorkflowOutcomeEvent for ManufacturingOrderSaga: " + ex.getMessage(), ex);
        }
    }
}
