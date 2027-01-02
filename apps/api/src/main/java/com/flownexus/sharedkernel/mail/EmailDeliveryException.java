package com.flownexus.sharedkernel.mail;

public class EmailDeliveryException extends RuntimeException {

    private final String providerName;
    private final int httpStatus;
    private final boolean retryable;
    private final Long retryAfterSeconds;

    public EmailDeliveryException(
            String message,
            String providerName,
            int httpStatus,
            boolean retryable,
            Long retryAfterSeconds,
            Throwable cause
    ) {
        super(message, cause);
        this.providerName = providerName;
        this.httpStatus = httpStatus;
        this.retryable = retryable;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public EmailDeliveryException(String message, String providerName, int httpStatus, boolean retryable) {
        this(message, providerName, httpStatus, retryable, null, null);
    }

    public String getProviderName() {
        return providerName;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
