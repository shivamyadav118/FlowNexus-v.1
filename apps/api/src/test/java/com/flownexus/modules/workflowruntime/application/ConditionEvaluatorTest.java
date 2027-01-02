package com.flownexus.modules.workflowruntime.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionEvaluatorTest {

    private final ConditionEvaluator evaluator = new ConditionEvaluator(new ObjectMapper());

    @Test
    void validExpressionsEvaluateDeterministically() {
        assertTrue(evaluator.evaluate("amount > 1000", "{\"amount\":1500}"));
        assertFalse(evaluator.evaluate("amount > 1000", "{\"amount\":500}"));
        assertTrue(evaluator.evaluate("amount >= -5.5", "{\"amount\":-5.5}"));
        assertTrue(evaluator.evaluate("stock_available == \"NO\"", "{\"stock_available\":\"NO\"}"));
        assertTrue(evaluator.evaluate("urgent == true", "{\"urgent\":true}"));
        assertTrue(evaluator.evaluate("status == APPROVED", "{\"status\":\"APPROVED\"}"));
    }

    @Test
    void malformedComparisonOperatorsAreRejected_DefP503() {
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluate("amount >> 1000", "{\"amount\":1500}"));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluate("amount << 1000", "{\"amount\":500}"));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluate("amount === 1000", "{\"amount\":1000}"));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluate("amount >", "{\"amount\":1000}"));
    }
}
