package com.flownexus.modules.operationregistry.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.sharedkernel.operations.OperationContractSchema;
import com.flownexus.sharedkernel.operations.OperationFieldRule;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;

/**
 * Pure declarative path-based input and output mapper for workflow-bound business operations (R5).
 * Strictly prohibits SpEL, scripts, reflection, or dynamic code execution.
 */
@Component
public class OperationMappingService {

    private static final String SOURCE_WORKFLOW_VARIABLE = "WORKFLOW_VARIABLE";
    private static final Pattern SAFE_PATH_PATTERN =
            Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_-]*(?:\\.[a-zA-Z_][a-zA-Z0-9_-]*)*$");

    private static final Set<String> PROTECTED_SYSTEM_VARIABLES = Set.of(
            "tenantid", "organizationid", "instanceid", "workflowdefinitionid",
            "workflowversionid", "requesterid", "status", "currentphaseid",
            "idempotencykey", "submittedat", "completedat", "createdat",
            "updatedat", "actorid", "approverid", "systemexecutorid",
            "system", "__system", "__operationmetadata", "evaluatedat",
            "reserved", "reservationcreated", "formdata", "executionvariables",
            "operationevaluations"
    );

    private final ObjectMapper objectMapper;

    public OperationMappingService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Map<String, VariableBindingRule> validateAndParseInputMapping(
            OperationContractSchema inputSchema,
            String inputMappingJson
    ) {
        if (inputMappingJson == null || inputMappingJson.isBlank()) {
            throw new IllegalArgumentException("inputMappingJson is required");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(inputMappingJson);
        } catch (Exception ex) {
            throw new IllegalArgumentException("inputMappingJson must be valid JSON", ex);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("inputMappingJson must be a JSON object");
        }

        Map<String, OperationFieldRule> fieldRules = indexRules(inputSchema);
        Map<String, VariableBindingRule> parsed = new LinkedHashMap<>();

        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String inputField = entry.getKey();
            if (!fieldRules.containsKey(inputField)) {
                throw new IllegalArgumentException("Undeclared operation input field in mapping: " + inputField);
            }
            JsonNode spec = entry.getValue();
            if (spec == null || !spec.isObject()) {
                throw new IllegalArgumentException("Input mapping rule for '" + inputField + "' must be an object");
            }
            Iterator<String> specKeys = spec.fieldNames();
            while (specKeys.hasNext()) {
                String k = specKeys.next();
                if (!"source".equals(k) && !"path".equals(k)) {
                    throw new IllegalArgumentException("Unsupported mapping attribute '" + k + "' for field: " + inputField);
                }
            }
            String source = spec.path("source").asText("").trim();
            String path = spec.path("path").asText("").trim();
            if (!SOURCE_WORKFLOW_VARIABLE.equals(source)) {
                throw new IllegalArgumentException(
                        "Unsupported input mapping source '" + source + "' for field '" + inputField
                                + "'; only " + SOURCE_WORKFLOW_VARIABLE + " is permitted");
            }
            if (!SAFE_PATH_PATTERN.matcher(path).matches()) {
                throw new IllegalArgumentException("Unsafe or invalid variable path for input field: " + inputField);
            }
            parsed.put(inputField, new VariableBindingRule(source, path));
        }

        for (OperationFieldRule rule : inputSchema.fields()) {
            if (rule.required() && !parsed.containsKey(rule.name())) {
                throw new IllegalArgumentException("Required operation input field is not mapped: " + rule.name());
            }
        }
        for (List<String> oneOfGroup : inputSchema.requireAtLeastOneOf()) {
            boolean anyMapped = oneOfGroup.stream().anyMatch(parsed::containsKey);
            if (!anyMapped) {
                throw new IllegalArgumentException(
                        "At least one input field from group [" + String.join(", ", oneOfGroup) + "] must be mapped");
            }
        }
        return Collections.unmodifiableMap(parsed);
    }

    public Map<String, String> validateAndParseOutputMapping(
            OperationContractSchema outputSchema,
            String outputMappingJson
    ) {
        if (outputMappingJson == null || outputMappingJson.isBlank()) {
            return Map.of();
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(outputMappingJson);
        } catch (Exception ex) {
            throw new IllegalArgumentException("outputMappingJson must be valid JSON", ex);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("outputMappingJson must be a JSON object");
        }

        Map<String, OperationFieldRule> outputRules = indexRules(outputSchema);
        Map<String, String> parsed = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String targetVar = entry.getKey() == null ? "" : entry.getKey().trim();
            if (!SAFE_PATH_PATTERN.matcher(targetVar).matches()) {
                throw new IllegalArgumentException("Invalid workflow output variable path: " + targetVar);
            }
            if (isProtectedVariable(targetVar)) {
                throw new IllegalArgumentException("Output mapping cannot overwrite protected system variable: " + targetVar);
            }
            JsonNode valNode = entry.getValue();
            if (valNode == null || !valNode.isTextual()) {
                throw new IllegalArgumentException("Output mapping value for '" + targetVar + "' must be an operation output field name");
            }
            String sourceOutputField = valNode.asText().trim();
            OperationFieldRule rule = outputRules.get(sourceOutputField);
            if (rule == null) {
                throw new IllegalArgumentException("Undeclared operation output field in mapping: " + sourceOutputField);
            }
            if (rule.sensitive()) {
                throw new IllegalArgumentException("Sensitive operation output field cannot be mapped: " + sourceOutputField);
            }
            parsed.put(targetVar, sourceOutputField);
        }
        return Collections.unmodifiableMap(parsed);
    }

    public Map<String, Object> resolveInputs(
            OperationContractSchema inputSchema,
            String inputMappingJson,
            Map<String, Object> workflowVariables
    ) {
        Map<String, VariableBindingRule> rules = validateAndParseInputMapping(inputSchema, inputMappingJson);
        Map<String, Object> safeSource = workflowVariables == null ? Map.of() : workflowVariables;
        Map<String, Object> resolved = new LinkedHashMap<>();
        for (var entry : rules.entrySet()) {
            Object val = resolvePath(safeSource, entry.getValue().path());
            if (val != null && !(val instanceof String s && s.isBlank())) {
                resolved.put(entry.getKey(), val);
            }
        }
        return Collections.unmodifiableMap(resolved);
    }

    public Map<String, Object> mapOutputs(
            OperationContractSchema outputSchema,
            String outputMappingJson,
            Map<String, Object> sanitizedOutput
    ) {
        Map<String, String> rules = validateAndParseOutputMapping(outputSchema, outputMappingJson);
        Map<String, Object> source = sanitizedOutput == null ? Map.of() : sanitizedOutput;
        Map<String, Object> mapped = new LinkedHashMap<>();
        for (var entry : rules.entrySet()) {
            String targetVar = entry.getKey();
            String sourceField = entry.getValue();
            if (source.containsKey(sourceField)) {
                mapped.put(targetVar, source.get(sourceField));
            }
        }
        return Collections.unmodifiableMap(mapped);
    }

    public static Object resolvePath(Map<?, ?> root, String dottedPath) {
        if (root == null || dottedPath == null || dottedPath.isBlank()) {
            return null;
        }
        String[] segments = dottedPath.split("\\.");
        Object current = root;
        for (String seg : segments) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(seg);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    public static boolean isProtectedVariable(String variablePath) {
        if (variablePath == null || variablePath.isBlank()) {
            return true;
        }
        String normalizedFull = variablePath.trim().toLowerCase(Locale.ROOT);
        int dot = normalizedFull.indexOf('.');
        String rootSegment = dot >= 0 ? normalizedFull.substring(0, dot) : normalizedFull;
        return PROTECTED_SYSTEM_VARIABLES.contains(normalizedFull)
                || PROTECTED_SYSTEM_VARIABLES.contains(rootSegment)
                || rootSegment.startsWith("__");
    }

    private static Map<String, OperationFieldRule> indexRules(OperationContractSchema schema) {
        Map<String, OperationFieldRule> map = new LinkedHashMap<>();
        for (OperationFieldRule r : schema.fields()) {
            map.put(r.name(), r);
        }
        return map;
    }

    public Map<String, Object> parseJsonToMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid workflow variable JSON payload", ex);
        }
    }

    public record VariableBindingRule(String source, String path) {
    }
}
