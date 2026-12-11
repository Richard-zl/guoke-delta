package com.delta.order.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderForceRulesTest {

    @Test
    void inProgress_reassignNeedsReset() {
        // 进行中改派要先清空打手
        assertNull(OrderForceRules.reassignAllowed("IN_PROGRESS"));
        assertTrue(OrderForceRules.needsReset("IN_PROGRESS"));
        assertTrue(OrderForceRules.needsReset("COMPLETED"));
    }

    @Test
    void paid_reassignDirectly() {
        // 待接单、已指派直接走现有指派
        assertNull(OrderForceRules.reassignAllowed("PAID"));
        assertFalse(OrderForceRules.needsReset("PAID"));
        assertFalse(OrderForceRules.needsReset("ASSIGNED"));
    }

    @Test
    void disputed_reassignRejected() {
        assertNotNull(OrderForceRules.reassignAllowed("DISPUTED"));
        assertNotNull(OrderForceRules.reassignAllowed("CONFIRMED"));
    }

    @Test
    void refund_amountWithinPaid() {
        assertNull(OrderForceRules.refundAllowed("COMPLETED",
                new BigDecimal("50"), new BigDecimal("100")));
        assertNull(OrderForceRules.refundAllowed("ACCEPTED",
                new BigDecimal("100"), new BigDecimal("100")));
    }

    @Test
    void refund_amountOutOfRange() {
        assertNotNull(OrderForceRules.refundAllowed("COMPLETED",
                new BigDecimal("150"), new BigDecimal("100")));
        assertNotNull(OrderForceRules.refundAllowed("COMPLETED",
                BigDecimal.ZERO, new BigDecimal("100")));
        assertNotNull(OrderForceRules.refundAllowed("COMPLETED",
                null, new BigDecimal("100")));
    }

    @Test
    void refund_terminalStatusRejected() {
        assertNotNull(OrderForceRules.refundAllowed("CONFIRMED",
                new BigDecimal("50"), new BigDecimal("100")));
        assertNotNull(OrderForceRules.refundAllowed("REFUNDED",
                new BigDecimal("50"), new BigDecimal("100")));
    }
}
