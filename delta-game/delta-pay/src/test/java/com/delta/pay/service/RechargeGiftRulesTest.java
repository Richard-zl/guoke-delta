package com.delta.pay.service;

import com.delta.common.exception.BusinessException;
import com.delta.pay.entity.RechargeGiftRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RechargeGiftRulesTest {

    private static RechargeGiftRule rule(String min, String gift, int status) {
        RechargeGiftRule r = new RechargeGiftRule();
        r.setMinAmount(new BigDecimal(min));
        r.setGiftAmount(new BigDecimal(gift));
        r.setStatus(status);
        return r;
    }

    private static final List<RechargeGiftRule> RULES = List.of(
            rule("100", "5", 1),
            rule("500", "30", 1),
            rule("1000", "99", 0)   // 停用档不参与计算
    );

    @Test
    void belowFirstThresholdGetsNoGift() {
        assertEquals(0, RechargeGiftRules.pick(RULES, new BigDecimal("99")).compareTo(BigDecimal.ZERO));
    }

    @Test
    void exactThresholdHitsRule() {
        assertEquals(0, RechargeGiftRules.pick(RULES, new BigDecimal("100")).compareTo(new BigDecimal("5")));
    }

    @Test
    void multipleTiersPickHighestOnly() {
        // 600 同时满足 100 和 500 两档，只取 500 档的 30，不累加为 35
        assertEquals(0, RechargeGiftRules.pick(RULES, new BigDecimal("600")).compareTo(new BigDecimal("30")));
    }

    @Test
    void disabledTierIsIgnored() {
        // 1000 只命中停用档，应取启用的 500 档
        assertEquals(0, RechargeGiftRules.pick(RULES, new BigDecimal("1000")).compareTo(new BigDecimal("30")));
    }

    @Test
    void emptyRulesReturnZero() {
        assertEquals(0, RechargeGiftRules.pick(List.of(), new BigDecimal("600")).compareTo(BigDecimal.ZERO));
        assertEquals(0, RechargeGiftRules.pick(null, new BigDecimal("600")).compareTo(BigDecimal.ZERO));
    }

    @Test
    void validateRejectsInvalidAmounts() {
        assertThrows(BusinessException.class, () -> RechargeGiftRules.validateAmounts(BigDecimal.ZERO, BigDecimal.ONE));
        assertThrows(BusinessException.class, () -> RechargeGiftRules.validateAmounts(BigDecimal.TEN, BigDecimal.ZERO));
        assertThrows(BusinessException.class, () -> RechargeGiftRules.validateAmounts(BigDecimal.TEN, BigDecimal.TEN));
        assertThrows(BusinessException.class, () -> RechargeGiftRules.validateAmounts(BigDecimal.TEN, new BigDecimal("11")));
    }

    @Test
    void validateAcceptsValidAmounts() {
        assertDoesNotThrow(() -> RechargeGiftRules.validateAmounts(new BigDecimal("100"), new BigDecimal("5")));
    }
}
