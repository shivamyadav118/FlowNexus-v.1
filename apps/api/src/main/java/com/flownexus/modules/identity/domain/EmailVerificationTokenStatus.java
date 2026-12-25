package com.flownexus.modules.identity.domain;

public enum EmailVerificationTokenStatus {
    PENDING,
    USED,
    REVOKED,
    EXPIRED
}
