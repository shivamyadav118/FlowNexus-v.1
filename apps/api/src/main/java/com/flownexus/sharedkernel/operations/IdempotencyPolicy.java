package com.flownexus.sharedkernel.operations;

public enum IdempotencyPolicy {
    NONE,
    KEY_REQUIRED_FOR_WRITE,
    KEY_MANDATORY
}
