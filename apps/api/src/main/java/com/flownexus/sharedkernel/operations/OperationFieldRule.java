package com.flownexus.sharedkernel.operations;

import java.util.List;
import java.util.Objects;

/**
 * Framework-independent declarative validation rule for an operation input or output field.
 */
public record OperationFieldRule(
        String name,
        OperationFieldType type,
        boolean required,
        String description,
        Integer minLength,
        Integer maxLength,
        Long minValue,
        Long maxValue,
        String pattern,
        List<String> allowedValues,
        boolean sensitive
) {
    public OperationFieldRule {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Field rule name is required");
        }
        Objects.requireNonNull(type, "Field type is required for " + name);
        if (minLength != null && maxLength != null && minLength > maxLength) {
            throw new IllegalArgumentException("minLength cannot exceed maxLength for " + name);
        }
        if (minValue != null && maxValue != null && minValue > maxValue) {
            throw new IllegalArgumentException("minValue cannot exceed maxValue for " + name);
        }
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }

    public static OperationFieldRule stringField(
            String name, boolean required, String description, int minLen, int maxLen, String pattern) {
        return new OperationFieldRule(name, OperationFieldType.STRING, required, description,
                minLen, maxLen, null, null, pattern, List.of(), false);
    }

    public static OperationFieldRule uuidField(String name, boolean required, String description) {
        return new OperationFieldRule(name, OperationFieldType.UUID, required, description,
                null, null, null, null, null, List.of(), false);
    }

    public static OperationFieldRule integerField(
            String name, boolean required, String description, long minVal, long maxVal) {
        return new OperationFieldRule(name, OperationFieldType.INTEGER, required, description,
                null, null, minVal, maxVal, null, List.of(), false);
    }

    public static OperationFieldRule boolField(String name, boolean required, String description) {
        return new OperationFieldRule(name, OperationFieldType.BOOLEAN, required, description,
                null, null, null, null, null, List.of(), false);
    }

    public static OperationFieldRule arrayField(String name, boolean required, String description) {
        return new OperationFieldRule(name, OperationFieldType.ARRAY, required, description,
                null, null, null, null, null, List.of(), false);
    }
}
