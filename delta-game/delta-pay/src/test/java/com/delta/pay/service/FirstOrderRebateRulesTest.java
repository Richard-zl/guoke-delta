package com.delta.pay.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FirstOrderRebateRulesTest {

    @Test
    void rebateRoundsHalfUp() {
        assertEquals(0, FirstOrderRebateRules.rebate(new BigDecimal("100"), new BigDecimal("0.05"))
                .compareTo(new BigDecimal("5.00")));
        assertEquals(0, FirstOrderRebateRules.rebate(new BigDecimal("33.33"), new BigDecimal("0.05"))
                .compareTo(new BigDecimal("1.67")));
    }

    @Test
    void parseRateRejectsInvalid() {
        assertNull(FirstOrderRebateRules.parseRate(null));
        assertNull(FirstOrderRebateRules.parseRate(""));
        assertNull(FirstOrderRebateRules.parseRate("abc"));
        assertNull(FirstOrderRebateRules.parseRate("0"));
        assertNull(FirstOrderRebateRules.parseRate("-0.1"));
        assertNull(FirstOrderRebateRules.parseRate("0.51"));
        assertEquals(0, FirstOrderRebateRules.parseRate("0.05").compareTo(new BigDecimal("0.05")));
        assertEquals(0, FirstOrderRebateRules.parseRate("0.5").compareTo(new BigDecimal("0.5")));
    }

    @Test
    void clawbackFullRefundTakesRemainder() {
        BigDecimal due = FirstOrderRebateRules.clawbackDue(
                new BigDecimal("100"), new BigDecimal("5.00"), BigDecimal.ZERO, new BigDecimal("100"));
        assertEquals(0, due.compareTo(new BigDecimal("5.00")));
    }

    @Test
    void clawbackPartialThenRemainderDoesNotExceedRebate() {
        BigDecimal first = FirstOrderRebateRules.clawbackDue(
                new BigDecimal("100"), new BigDecimal("5.00"), BigDecimal.ZERO, new BigDecimal("50"));
        assertEquals(0, first.compareTo(new BigDecimal("2.50")));
        BigDecimal second = FirstOrderRebateRules.clawbackDue(
                new BigDecimal("100"), new BigDecimal("5.00"), first, new BigDecimal("50"));
        assertEquals(0, second.compareTo(new BigDecimal("2.50")));
        BigDecimal extra = FirstOrderRebateRules.clawbackDue(
                new BigDecimal("100"), new BigDecimal("5.00"), new BigDecimal("5.00"), new BigDecimal("50"));
        assertEquals(0, extra.compareTo(BigDecimal.ZERO));
    }

    @Test
    void parseCategoryIdsIgnoresBlankAndInvalid() {
        assertEquals(Set.of(), FirstOrderRebateRules.parseCategoryIds(null));
        assertEquals(Set.of(), FirstOrderRebateRules.parseCategoryIds("  , abc "));
        assertEquals(Set.of(12L, 34L), FirstOrderRebateRules.parseCategoryIds("12, 34,abc,0"));
    }
}
