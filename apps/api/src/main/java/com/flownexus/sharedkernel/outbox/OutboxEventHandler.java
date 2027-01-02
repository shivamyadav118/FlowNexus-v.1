package com.flownexus.sharedkernel.outbox;

/**
 * SPI for modules that handle dispatched Outbox events outside the producer's local DB transaction.
 */
public interface OutboxEventHandler {

    boolean supports(String eventType, String aggregateType);

    void handle(OutboxEnvelope envelope);
}
