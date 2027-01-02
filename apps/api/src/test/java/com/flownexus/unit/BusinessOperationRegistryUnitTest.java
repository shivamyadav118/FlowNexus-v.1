package com.flownexus.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flownexus.modules.operationregistry.application.OperationRegistryCatalog;
import com.flownexus.modules.operationregistry.application.OperationSchemaValidator;
import com.flownexus.modules.operationregistry.domain.BusinessOperationConfig;
import com.flownexus.sharedkernel.operations.*;
import com.flownexus.sharedkernel.security.ScopeType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BusinessOperationRegistryUnitTest {

    private final OperationSchemaValidator validator = new OperationSchemaValidator(new ObjectMapper());

    @Test
    void startupValidationRejectsDuplicateOperationCodesAndInvalidDescriptors() {
        BusinessOperationDescriptor desc = sampleDescriptor("PILOT_READ_TEST", OperationExecutionMode.READ_ONLY, ApprovalRequirement.NONE);
        BusinessOperationHandler h1 = new StubHandler(desc);
        BusinessOperationHandler h2 = new StubHandler(desc);

        assertThatThrownBy(() -> OperationRegistryCatalog.validateAndIndexHandlers(List.of(h1, h2)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Duplicate BusinessOperationDescriptor operationCode");

        assertThatThrownBy(() -> sampleDescriptor("bad-code", OperationExecutionMode.READ_ONLY, ApprovalRequirement.NONE))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> sampleDescriptor("VALID_GATED_OP", OperationExecutionMode.APPROVAL_GATED, ApprovalRequirement.NONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("APPROVAL_GATED");

        assertThatThrownBy(() -> sampleDescriptor("VALID_READ_OP", OperationExecutionMode.READ_ONLY, ApprovalRequirement.MANDATORY))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("READ_ONLY");
    }

    @Test
    void startupValidationRejectsBrokenRegexAndUndeclaredOneOfField() {
        BusinessOperationDescriptor badRegex = new BusinessOperationDescriptor(
                "BAD_REGEX_OP",
                "manufacturing",
                "Bad Regex",
                "Invalid pattern",
                1,
                new OperationContractSchema(
                        1,
                        List.of(OperationFieldRule.stringField("sku", true, "SKU", 1, 20, "[unclosed")),
                        List.of(),
                        false
                ),
                new OperationContractSchema(1, List.of(), List.of(), false),
                Set.of(ScopeType.ORGANIZATION),
                "MFG_INVENTORY_READ",
                OperationExecutionMode.READ_ONLY,
                ApprovalRequirement.NONE,
                IdempotencyPolicy.NONE,
                AuditPolicy.ALWAYS,
                List.of(),
                null
        );
        assertThatThrownBy(() -> OperationRegistryCatalog.validateAndIndexHandlers(List.of(new StubHandler(badRegex))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Invalid regex pattern");

        BusinessOperationDescriptor badOneOf = new BusinessOperationDescriptor(
                "BAD_ONEOF_OP",
                "manufacturing",
                "Bad OneOf",
                "Missing declared field",
                1,
                new OperationContractSchema(
                        1,
                        List.of(OperationFieldRule.integerField("qty", true, "Qty", 1, 10)),
                        List.of(List.of("sku", "productId")),
                        false
                ),
                new OperationContractSchema(1, List.of(), List.of(), false),
                Set.of(ScopeType.ORGANIZATION),
                "MFG_INVENTORY_READ",
                OperationExecutionMode.READ_ONLY,
                ApprovalRequirement.NONE,
                IdempotencyPolicy.NONE,
                AuditPolicy.ALWAYS,
                List.of(),
                null
        );
        assertThatThrownBy(() -> OperationRegistryCatalog.validateAndIndexHandlers(List.of(new StubHandler(badOneOf))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("undeclared field");
    }

    @Test
    void executionIdentitiesSeparateRequesterApproverAndSystemExecutor() {
        UUID requester = UUID.randomUUID();
        UUID approver = UUID.randomUUID();
        UUID system = UUID.randomUUID();

        OperationExecutionIdentities direct = OperationExecutionIdentities.directRequest(requester);
        assertThat(direct.requesterId()).isEqualTo(requester);
        assertThat(direct.approverId()).isNull();
        assertThat(direct.systemExecutorId()).isNull();

        OperationExecutionIdentities postApproval = OperationExecutionIdentities.postApproval(requester, approver, system);
        assertThat(postApproval.requesterId()).isEqualTo(requester);
        assertThat(postApproval.approverId()).isEqualTo(approver);
        assertThat(postApproval.systemExecutorId()).isEqualTo(system);

        assertThatThrownBy(() -> OperationExecutionIdentities.postApproval(requester, null, system))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void schemaValidatorValidatesStrictInputMasksSensitiveOutputAndHashesCanonically() {
        OperationContractSchema inSchema = new OperationContractSchema(
                1,
                List.of(
                        OperationFieldRule.uuidField("productId", false, "Product UUID"),
                        OperationFieldRule.stringField("sku", false, "SKU", 1, 64, "^[A-Za-z0-9_-]+$"),
                        OperationFieldRule.integerField("requestedQty", true, "Qty", 1, 1000)
                ),
                List.of(List.of("productId", "sku")),
                false
        );

        Map<String, Object> valid = validator.validateAndNormalizeInput(
                inSchema, Map.of("sku", " FAN-100 ", "requestedQty", 25));
        assertThat(valid).containsEntry("sku", "FAN-100").containsEntry("requestedQty", 25L);

        // Missing oneOf group
        assertThatThrownBy(() -> validator.validateAndNormalizeInput(inSchema, Map.of("requestedQty", 10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At least one");

        // Unexpected field rejected
        assertThatThrownBy(() -> validator.validateAndNormalizeInput(
                inSchema, Map.of("sku", "FAN-100", "requestedQty", 10, "tenantId", UUID.randomUUID().toString())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unexpected input property");

        // Fractional number rejected for integer field
        assertThatThrownBy(() -> validator.validateAndNormalizeInput(
                inSchema, Map.of("sku", "FAN-100", "requestedQty", 10.5)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exact integer");

        // Canonical SHA-256 independent of map insertion order
        String hash1 = validator.computeCanonicalSha256(Map.of("sku", "FAN-100", "requestedQty", 25L));
        Map<String, Object> reversedOrder = new LinkedHashMap<>();
        reversedOrder.put("requestedQty", 25L);
        reversedOrder.put("sku", "FAN-100");
        String hash2 = validator.computeCanonicalSha256(reversedOrder);
        assertThat(hash1).isEqualTo(hash2);

        // Sensitive output fields & undeclared keys stripped
        OperationContractSchema outSchema = new OperationContractSchema(
                1,
                List.of(
                        OperationFieldRule.stringField("sku", true, "SKU", 1, 64, null),
                        new OperationFieldRule("internalCost", OperationFieldType.NUMBER, false, "Hidden",
                                null, null, null, null, null, List.of(), true)
                ),
                List.of(),
                false
        );
        Map<String, Object> cleaned = validator.sanitizeOutput(
                outSchema, Map.of("sku", "FAN-100", "internalCost", 99.5, "secretToken", "xyz"));
        assertThat(cleaned).containsOnlyKeys("sku");
    }

    @Test
    void tenantConfigDefaultsDisabledAndNeverWeakensBaselineApproval() {
        BusinessOperationConfig cfg = new BusinessOperationConfig(
                UUID.randomUUID(), UUID.randomUUID(), "TEST_OP", Instant.now());
        assertThat(cfg.isEnabled()).isFalse();

        // Weakening baseline OPTIONAL -> NONE blocked
        assertThatThrownBy(() -> cfg.applyUpdate(
                true, ApprovalRequirement.OPTIONAL, ApprovalRequirement.NONE, 1, 1, null, UUID.randomUUID(), Instant.now()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot weaken");

        // Tightening NONE -> MANDATORY allowed
        cfg.applyUpdate(true, ApprovalRequirement.NONE, ApprovalRequirement.MANDATORY, 1, 1, null, UUID.randomUUID(), Instant.now());
        assertThat(cfg.effectiveApprovalRequirement(ApprovalRequirement.NONE)).isEqualTo(ApprovalRequirement.MANDATORY);
    }

    private static BusinessOperationDescriptor sampleDescriptor(
            String code, OperationExecutionMode mode, ApprovalRequirement approval) {
        return new BusinessOperationDescriptor(
                code,
                "manufacturing",
                "Sample Operation",
                "Sample description",
                1,
                new OperationContractSchema(
                        1,
                        List.of(OperationFieldRule.integerField("requestedQty", true, "Qty", 1, 1000)),
                        List.of(),
                        false
                ),
                new OperationContractSchema(1, List.of(), List.of(), false),
                Set.of(ScopeType.ORGANIZATION),
                "MFG_INVENTORY_READ",
                mode,
                approval,
                IdempotencyPolicy.NONE,
                AuditPolicy.ALWAYS,
                List.of(),
                null
        );
    }

    private record StubHandler(BusinessOperationDescriptor descriptor) implements BusinessOperationHandler {
        @Override
        public OperationExecutionResult execute(OperationExecutionContext context) {
            return OperationExecutionResult.ok(Map.of());
        }
    }
}
