package com.flownexus.modules.workflowruntime.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Safe expression evaluator for CONDITION nodes (no script engine / eval injection).
 * Supports single comparisons of the form:
 *   <fieldKey> <op> <literal>
 * where <op> is one of: >=, <=, !=, ==, >, <
 * and <literal> is a number, boolean, or single/double-quoted string.
 */
@Component
public class ConditionEvaluator {

    private static final Pattern EXPR_PATTERN = Pattern.compile(
            "^\\s*([a-zA-Z0-9_.-]+)\\s*(>=|<=|!=|==|>|<)\\s*(-?\\d+(?:\\.\\d+)?|true|false|TRUE|FALSE|\"[^\"]*\"|'[^']*'|[a-zA-Z_][a-zA-Z0-9_.-]*)\\s*$");

    private final ObjectMapper objectMapper;

    public ConditionEvaluator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public boolean evaluate(String expression, String formDataJson) {
        return evaluate(expression, formDataJson, null);
    }

    public boolean evaluate(String expression, String formDataJson, String executionVariablesJson) {
        if (expression == null || expression.isBlank()) {
            return false;
        }
        Matcher m = EXPR_PATTERN.matcher(expression);
        if (!m.matches()) {
            throw new IllegalArgumentException("Unsupported condition expression syntax: " + expression);
        }
        String fieldKey = m.group(1);
        String op = m.group(2);
        String rawRhs = m.group(3);

        com.fasterxml.jackson.databind.node.ObjectNode mergedRoot;
        try {
            JsonNode baseNode = (formDataJson == null || formDataJson.isBlank())
                    ? objectMapper.createObjectNode()
                    : objectMapper.readTree(formDataJson);
            mergedRoot = baseNode.isObject()
                    ? ((com.fasterxml.jackson.databind.node.ObjectNode) baseNode).deepCopy()
                    : objectMapper.createObjectNode();

            if (executionVariablesJson != null && !executionVariablesJson.isBlank()) {
                JsonNode execNode = objectMapper.readTree(executionVariablesJson);
                if (execNode != null && execNode.isObject()) {
                    execNode.fields().forEachRemaining(e -> mergedRoot.set(e.getKey(), e.getValue()));
                }
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid workflow variables JSON for condition evaluation.", e);
        }

        JsonNode fieldNode = resolveJsonField(mergedRoot, fieldKey);
        if (fieldNode == null || fieldNode.isNull()) {
            return false;
        }

        // Numeric comparison
        if (fieldNode.isNumber() && isNumeric(rawRhs)) {
            BigDecimal lhs = fieldNode.decimalValue();
            BigDecimal rhs = new BigDecimal(rawRhs);
            int cmp = lhs.compareTo(rhs);
            return switch (op) {
                case ">" -> cmp > 0;
                case ">=" -> cmp >= 0;
                case "<" -> cmp < 0;
                case "<=" -> cmp <= 0;
                case "==" -> cmp == 0;
                case "!=" -> cmp != 0;
                default -> false;
            };
        }

        // Boolean comparison
        if (fieldNode.isBoolean() && ("true".equalsIgnoreCase(rawRhs) || "false".equalsIgnoreCase(rawRhs))) {
            boolean lhs = fieldNode.asBoolean();
            boolean rhs = Boolean.parseBoolean(rawRhs);
            return switch (op) {
                case "==" -> lhs == rhs;
                case "!=" -> lhs != rhs;
                default -> false;
            };
        }

        // String comparison (strip matching surrounding quotes)
        String lhsStr = fieldNode.asText();
        String rhsStr = stripQuotes(rawRhs);
        return switch (op) {
            case "==" -> lhsStr.equals(rhsStr);
            case "!=" -> !lhsStr.equals(rhsStr);
            default -> false;
        };
    }

    private JsonNode resolveJsonField(JsonNode root, String fieldKey) {
        if (root == null || fieldKey == null) {
            return null;
        }
        JsonNode direct = root.get(fieldKey);
        if (direct != null) {
            return direct;
        }
        if (!fieldKey.contains(".")) {
            return null;
        }
        JsonNode cur = root;
        for (String part : fieldKey.split("\\.")) {
            if (cur == null || !cur.isObject()) {
                return null;
            }
            cur = cur.get(part);
        }
        return cur;
    }

    private boolean isNumeric(String s) {
        try {
            new BigDecimal(s);
            return true;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private String stripQuotes(String s) {
        if ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\""))) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }
}
