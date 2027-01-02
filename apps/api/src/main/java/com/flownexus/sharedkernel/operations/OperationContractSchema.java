package com.flownexus.sharedkernel.operations;

import java.util.List;
import java.util.Objects;

/**
 * Pure-Java contract specification describing input or output structure without Jackson/framework coupling.
 */
public record OperationContractSchema(
        int contractVersion,
        List<OperationFieldRule> fields,
        List<List<String>> requireAtLeastOneOf,
        boolean additionalPropertiesAllowed
) {
    public OperationContractSchema {
        if (contractVersion < 1) {
            throw new IllegalArgumentException("contractVersion must be >= 1");
        }
        Objects.requireNonNull(fields, "fields are required");
        fields = List.copyOf(fields);
        requireAtLeastOneOf = requireAtLeastOneOf == null
                ? List.of()
                : requireAtLeastOneOf.stream().map(List::copyOf).toList();
    }
}
