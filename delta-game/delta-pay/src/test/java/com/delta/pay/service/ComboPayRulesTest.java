package com.delta.pay.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ComboPayRulesTest {

    @Test
    void deduct_zeroBalance_isFullWechat() {
        ComboPayRules.Split split = ComboPayRules.deduct(new BigDecimal("100.00"), BigDecimal.ZERO);
        assertMoney("0.00", split.balanceDeduct());
        assertMoney("100.00", split.wechatPay());
    }

    @Test
    void deduct_balanceLessThanOrder_usesAllAvailable() {
        ComboPayRules.Split split = ComboPayRules.deduct(new BigDecimal("100.00"), new BigDecimal("30.00"));
        assertMoney("30.00", split.balanceDeduct());
        assertMoney("70.00", split.wechatPay());
    }

    @Test
    void deduct_balanceEqualsOrder_leavesOneCentOnWechat() {
        ComboPayRules.Split split = ComboPayRules.deduct(new BigDecimal("100.00"), new BigDecimal("100.00"));
        assertMoney("99.99", split.balanceDeduct());
        assertMoney("0.01", split.wechatPay());
    }

    @Test
    void deduct_orderIsOneCent_cannotDeduct() {
        ComboPayRules.Split split = ComboPayRules.deduct(new BigDecimal("0.01"), new BigDecimal("50.00"));
        assertMoney("0.00", split.balanceDeduct());
        assertMoney("0.01", split.wechatPay());
    }

    @Test
    void allocateRefund_full_splitsWechatThenBalance() {
        ComboPayRules.RefundSplit split = ComboPayRules.allocateRefund(
                new BigDecimal("100.00"), new BigDecimal("70.00"), new BigDecimal("30.00"));
        assertMoney("70.00", split.wechatRefund());
        assertMoney("30.00", split.balanceRefund());
    }

    @Test
    void allocateRefund_partialWithinWechat_doesNotTouchBalance() {
        ComboPayRules.RefundSplit split = ComboPayRules.allocateRefund(
                new BigDecimal("50.00"), new BigDecimal("70.00"), new BigDecimal("30.00"));
        assertMoney("50.00", split.wechatRefund());
        assertMoney("0.00", split.balanceRefund());
    }

    @Test
    void allocateRefund_exactWechat_stopsAtWechat() {
        ComboPayRules.RefundSplit split = ComboPayRules.allocateRefund(
                new BigDecimal("70.00"), new BigDecimal("70.00"), new BigDecimal("30.00"));
        assertMoney("70.00", split.wechatRefund());
        assertMoney("0.00", split.balanceRefund());
    }

    @Test
    void allocateRefund_crossesIntoBalance() {
        ComboPayRules.RefundSplit split = ComboPayRules.allocateRefund(
                new BigDecimal("80.00"), new BigDecimal("70.00"), new BigDecimal("30.00"));
        assertMoney("70.00", split.wechatRefund());
        assertMoney("10.00", split.balanceRefund());
    }

    @Test
    void allocateRefund_overPaidTotal_throws() {
        assertThrows(IllegalArgumentException.class, () -> ComboPayRules.allocateRefund(
                new BigDecimal("101.00"), new BigDecimal("70.00"), new BigDecimal("30.00")));
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, actual.compareTo(new BigDecimal(expected)));
    }
}
