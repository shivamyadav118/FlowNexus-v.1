package com.flownexus.modules.notifications.domain;

public enum OutboxStatus {
    PENDING,
    IN_FLIGHT,
    DISPATCHED,
    RETRY_SCHEDULED,
    DEAD_LETTER
}
