package com.flownexus.sharedkernel.mail;

public record EmailResponse(
        String providerName,
        String messageId,
        int httpStatus,
        boolean accepted
) {}
