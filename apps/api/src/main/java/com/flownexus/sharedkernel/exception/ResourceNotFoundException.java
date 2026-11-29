package com.flownexus.sharedkernel.exception;

/**
 * Non-disclosing 404 exception used when a resource does not exist or belongs to another tenant.
 */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
