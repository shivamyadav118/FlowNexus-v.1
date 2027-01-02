package com.flownexus.sharedkernel.operations;

/**
 * SPI implemented by domain modules to expose safe, typed business operations without leaking internals.
 */
public interface BusinessOperationHandler {

    BusinessOperationDescriptor descriptor();

    OperationExecutionResult execute(OperationExecutionContext context);
}
