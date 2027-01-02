package com.flownexus.modules.operationregistry.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.flownexus.sharedkernel.operations.OperationContractSchema;
import com.flownexus.sharedkernel.operations.OperationFieldRule;
import com.flownexus.sharedkernel.operations.OperationFieldType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Validates operation inputs and sanitizes operation outputs against OperationContractSchema
 * using Jackson inside operationregistry (keeping sharedkernel.operations framework-independent).
 */
@Component
public class OperationSchemaValidator {

    private final ObjectMapper canonicalMapper;

    public OperationSchemaValidator(ObjectMapper objectMapper) {
        this.canonicalMapper = objectMapper.copy()
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public Map<String, Object> validateAndNormalizeInput(
            OperationContractSchema schema, Map<String, Object> rawInput) {
        Map<String, Object> source = rawInput == null ? Map.of() : rawInput;
        Map<String, OperationFieldRule> rulesByName = new LinkedHashMap<>();
        for (OperationFieldRule rule : schema.fields()) {
            rulesByName.put(rule.name(), rule);
        }

        if (!schema.additionalPropertiesAllowed()) {
            for (String key : source.keySet()) {
                if (!rulesByName.containsKey(key)) {
                    throw new IllegalArgumentException("Unexpected input property: " + key);
                }
            }
        }

        Map<String, Object> normalized = new LinkedHashMap<>();
        for (OperationFieldRule rule : schema.fields()) {
            Object rawVal = source.get(rule.name());
            if (isMissing(rawVal)) {
                if (rule.required()) {
                    throw new IllegalArgumentException("Missing required input property: " + rule.name());
                }
                continue;
            }
            normalized.put(rule.name(), coerceAndValidateValue(rule, rawVal));
        }

        if (schema.additionalPropertiesAllowed()) {
            for (var entry : source.entrySet()) {
                if (!rulesByName.containsKey(entry.getKey())) {
                    normalized.put(entry.getKey(), entry.getValue());
                }
            }
        }

        for (List<String> oneOfGroup : schema.requireAtLeastOneOf()) {
            boolean anyPresent = oneOfGroup.stream().anyMatch(normalized::containsKey);
            if (!anyPresent) {
                throw new IllegalArgumentException(
                        "At least one of the following properties is required: " + String.join(", ", oneOfGroup));
            }
        }
        return Collections.unmodifiableMap(normalized);
    }

    public Map<String, Object> sanitizeOutput(
            OperationContractSchema outputSchema, Map<String, Object> rawOutput) {
        if (rawOutput == null || rawOutput.isEmpty()) {
            return Map.of();
        }
        Map<String, OperationFieldRule> rulesByName = new LinkedHashMap<>();
        for (OperationFieldRule rule : outputSchema.fields()) {
            rulesByName.put(rule.name(), rule);
        }

        Map<String, Object> clean = new LinkedHashMap<>();
        for (var entry : rawOutput.entrySet()) {
            OperationFieldRule rule = rulesByName.get(entry.getKey());
            if (rule != null) {
                if (rule.sensitive()) {
                    continue;
                }
                if (entry.getValue() != null) {
                    validateOutputType(rule, entry.getValue());
                }
                clean.put(entry.getKey(), entry.getValue());
            } else if (outputSchema.additionalPropertiesAllowed()) {
                clean.put(entry.getKey(), entry.getValue());
            }
        }
        return Collections.unmodifiableMap(clean);
    }

    public String computeCanonicalSha256(Map<String, Object> normalizedInput) {
        try {
            byte[] json = canonicalMapper.writeValueAsBytes(normalizedInput == null ? Map.of() : normalizedInput);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json);
            return HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Failed to hash operation payload", ex);
        }
    }

    public String serializeJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return canonicalMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Failed to serialize JSON payload", ex);
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> parseJsonObject(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return canonicalMapper.readValue(json, Map.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("Invalid JSON object: " + ex.getMessage(), ex);
        }
    }

    private Object coerceAndValidateValue(OperationFieldRule rule, Object val) {
        return switch (rule.type()) {
            case STRING -> {
                if (!(val instanceof String s)) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be a string");
                }
                String trimmed = s.trim();
                validateStringConstraints(rule, trimmed);
                yield trimmed;
            }
            case UUID -> {
                if (!(val instanceof String s)) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be a UUID string");
                }
                try {
                    UUID parsed = UUID.fromString(s.trim());
                    yield parsed.toString();
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("Property " + rule.name() + " is not a valid UUID");
                }
            }
            case INTEGER -> {
                long num = parseWholeLong(rule.name(), val);
                if (rule.minValue() != null && num < rule.minValue()) {
                    throw new IllegalArgumentException(
                            "Property " + rule.name() + " must be >= " + rule.minValue());
                }
                if (rule.maxValue() != null && num > rule.maxValue()) {
                    throw new IllegalArgumentException(
                            "Property " + rule.name() + " must be <= " + rule.maxValue());
                }
                yield num;
            }
            case NUMBER -> {
                if (!(val instanceof Number n)) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be a number");
                }
                BigDecimal bd = new BigDecimal(n.toString());
                if (rule.minValue() != null && bd.compareTo(BigDecimal.valueOf(rule.minValue())) < 0) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be >= " + rule.minValue());
                }
                if (rule.maxValue() != null && bd.compareTo(BigDecimal.valueOf(rule.maxValue())) > 0) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be <= " + rule.maxValue());
                }
                yield bd.doubleValue();
            }
            case BOOLEAN -> {
                if (!(val instanceof Boolean b)) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be a boolean");
                }
                yield b;
            }
            case ARRAY -> {
                if (!(val instanceof List<?> list)) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be an array");
                }
                yield List.copyOf(list);
            }
            case OBJECT -> {
                if (!(val instanceof Map<?, ?> map)) {
                    throw new IllegalArgumentException("Property " + rule.name() + " must be an object");
                }
                yield map;
            }
        };
    }

    private static void validateStringConstraints(OperationFieldRule rule, String value) {
        if (rule.minLength() != null && value.length() < rule.minLength()) {
            throw new IllegalArgumentException("Property " + rule.name() + " length must be >= " + rule.minLength());
        }
        if (rule.maxLength() != null && value.length() > rule.maxLength()) {
            throw new IllegalArgumentException("Property " + rule.name() + " length must be <= " + rule.maxLength());
        }
        if (rule.pattern() != null && !Pattern.matches(rule.pattern(), value)) {
            throw new IllegalArgumentException("Property " + rule.name() + " has invalid format");
        }
        if (!rule.allowedValues().isEmpty() && !rule.allowedValues().contains(value)) {
            throw new IllegalArgumentException("Property " + rule.name() + " must be one of " + rule.allowedValues());
        }
    }

    private static long parseWholeLong(String name, Object val) {
        if (val instanceof Integer i) return i.longValue();
        if (val instanceof Long l) return l;
        if (val instanceof Number n) {
            BigDecimal bd = new BigDecimal(n.toString());
            try {
                return bd.longValueExact();
            } catch (ArithmeticException ex) {
                throw new IllegalArgumentException("Property " + name + " must be an exact integer");
            }
        }
        throw new IllegalArgumentException("Property " + name + " must be an integer");
    }

    private static void validateOutputType(OperationFieldRule rule, Object val) {
        boolean valid = switch (rule.type()) {
            case STRING, UUID -> val instanceof String;
            case INTEGER, NUMBER -> val instanceof Number;
            case BOOLEAN -> val instanceof Boolean;
            case ARRAY -> val instanceof List<?>;
            case OBJECT -> val instanceof Map<?, ?>;
        };
        if (!valid) {
            throw new IllegalStateException(
                    "Operation output violated schema contract on field " + rule.name()
                            + " (expected " + rule.type() + ")");
        }
    }

    private static boolean isMissing(Object val) {
        return val == null || (val instanceof String s && s.isBlank());
    }
}
