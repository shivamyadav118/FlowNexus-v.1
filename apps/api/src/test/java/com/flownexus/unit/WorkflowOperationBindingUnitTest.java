package com.flownexus.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.operationregistry.application.OperationBindingService;
import com.flownexus.modules.operationregistry.application.OperationMappingService;
import com.flownexus.modules.workflowruntime.application.ConditionEvaluator;
import com.flownexus.sharedkernel.operations.OperationContractSchema;
import com.flownexus.sharedkernel.operations.OperationFieldRule;
import com.flownexus.sharedkernel.operations.WorkflowOperationInvocationRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowOperationBindingUnitTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OperationMappingService mappingService = new OperationMappingService(objectMapper);
    private final ConditionEvaluator conditionEvaluator = new ConditionEvaluator(objectMapper);

    private final OperationContractSchema inputSchema = new OperationContractSchema(
            1,
            List.of(
                    OperationFieldRule.uuidField("productId", false, "Product UUID"),
                    OperationFieldRule.stringField("sku", false, "Product SKU", 1, 64, "^[A-Za-z0-9_-]+$"),
                    OperationFieldRule.integerField("requestedQty", true, "Requested qty", 1L, 10_000_000L)
            ),
            List.of(List.of("productId", "sku")),
            false
    );

    private final OperationContractSchema outputSchema = new OperationContractSchema(
            1,
            List.of(
                    OperationFieldRule.boolField("sufficientDirect", true, "Direct availability"),
                    OperationFieldRule.integerField("shortageQty", true, "Shortage qty", 0L, Long.MAX_VALUE),
                    OperationFieldRule.integerField("availableQty", true, "Available qty", 0L, Long.MAX_VALUE),
                    new OperationFieldRule("internalCost", com.flownexus.sharedkernel.operations.OperationFieldType.NUMBER,
                            false, "Sensitive internal cost", null, null, null, null, null, List.of(), true)
            ),
            List.of(),
            false
    );

    @Test
    void resolvesNestedAndTopLevelWorkflowVariablesSafely() {
        String inputMapping = """
                {
                  "sku": {"source": "WORKFLOW_VARIABLE", "path": "order.productSku"},
                  "requestedQty": {"source": "WORKFLOW_VARIABLE", "path": "requestedQty"}
                }
                """;
        Map<String, Object> resolved = mappingService.resolveInputs(
                inputSchema,
                inputMapping,
                Map.of("order", Map.of("productSku", "FAN-101"), "requestedQty", 25)
        );
        assertThat(resolved)
                .containsEntry("sku", "FAN-101")
                .containsEntry("requestedQty", 25);
    }

    @Test
    void rejectsUnsafeExpressionsUndeclaredInputsAndMissingRequiredMappings() {
        assertThatThrownBy(() -> mappingService.validateAndParseInputMapping(
                inputSchema,
                """
                {"sku": {"source": "SCRIPT", "path": "order.sku"}, "requestedQty": {"source": "WORKFLOW_VARIABLE", "path": "qty"}}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("WORKFLOW_VARIABLE");

        assertThatThrownBy(() -> mappingService.validateAndParseInputMapping(
                inputSchema,
                """
                {"sku": {"source": "WORKFLOW_VARIABLE", "path": "${T(java.lang.Runtime).getRuntime()}"}, "requestedQty": {"source": "WORKFLOW_VARIABLE", "path": "qty"}}
                """))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> mappingService.validateAndParseInputMapping(
                inputSchema,
                """
                {"unknownField": {"source": "WORKFLOW_VARIABLE", "path": "x"}, "sku": {"source": "WORKFLOW_VARIABLE", "path": "sku"}, "requestedQty": {"source": "WORKFLOW_VARIABLE", "path": "qty"}}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Undeclared");

        assertThatThrownBy(() -> mappingService.validateAndParseInputMapping(
                inputSchema,
                """
                {"sku": {"source": "WORKFLOW_VARIABLE", "path": "sku"}}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requestedQty");
    }

    @Test
    void mapsDeclaredOutputsAndBlocksProtectedVariablesAndSensitiveFields() {
        String outputMapping = """
                {
                  "inventoryAvailable": "sufficientDirect",
                  "stockShortageQty": "shortageQty",
                  "stockAvailableQty": "availableQty"
                }
                """;
        Map<String, Object> mapped = mappingService.mapOutputs(
                outputSchema,
                outputMapping,
                Map.of("sufficientDirect", false, "shortageQty", 5, "availableQty", 10)
        );
        assertThat(mapped)
                .containsEntry("inventoryAvailable", false)
                .containsEntry("stockShortageQty", 5)
                .containsEntry("stockAvailableQty", 10);

        assertThatThrownBy(() -> mappingService.validateAndParseOutputMapping(
                outputSchema,
                """
                {"tenantId": "sufficientDirect"}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("protected system variable");

        assertThatThrownBy(() -> mappingService.validateAndParseOutputMapping(
                outputSchema,
                """
                {"__internal": "sufficientDirect"}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("protected system variable");

        assertThatThrownBy(() -> mappingService.validateAndParseOutputMapping(
                outputSchema,
                """
                {"leakedCost": "internalCost"}
                """))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Sensitive");
    }

    @Test
    void idempotencyKeyIsBoundedDeterministicAndInstanceIsolated() {
        UUID tenant = UUID.randomUUID();
        UUID org = UUID.randomUUID();
        UUID def = UUID.randomUUID();
        UUID phase = UUID.randomUUID();
        UUID initiator = UUID.randomUUID();
        UUID inst1 = UUID.randomUUID();
        UUID inst2 = UUID.randomUUID();

        var req1 = new WorkflowOperationInvocationRequest(
                tenant, org, def, UUID.randomUUID(), inst1, phase, "node-1", initiator, initiator, 1, null, Map.of());
        var req1Retry = new WorkflowOperationInvocationRequest(
                tenant, org, def, UUID.randomUUID(), inst1, phase, "node-1", initiator, initiator, 1, null, Map.of());
        var req2 = new WorkflowOperationInvocationRequest(
                tenant, org, def, UUID.randomUUID(), inst2, phase, "node-1", initiator, initiator, 1, null, Map.of());

        String k1 = OperationBindingService.buildIdempotencyKey(req1);
        String k1Retry = OperationBindingService.buildIdempotencyKey(req1Retry);
        String k2 = OperationBindingService.buildIdempotencyKey(req2);

        assertThat(k1).hasSizeLessThanOrEqualTo(128);
        assertThat(k1).isEqualTo(k1Retry);
        assertThat(k1).isNotEqualTo(k2);
    }

    @Test
    void conditionEvaluatorReadsExecutionVariablesAndNestedPaths() {
        assertThat(conditionEvaluator.evaluate(
                "inventoryAvailable == false",
                "{\"order\":{\"productSku\":\"FAN-101\",\"requestedQty\":10}}",
                "{\"inventoryAvailable\":false,\"stockShortageQty\":4}"
        )).isTrue();

        assertThat(conditionEvaluator.evaluate(
                "order.requestedQty > 5",
                "{\"order\":{\"productSku\":\"FAN-101\",\"requestedQty\":10}}",
                null
        )).isTrue();
    }
}
