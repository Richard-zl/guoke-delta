package com.delta.order.service;

import com.delta.order.entity.Order;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderAmountsTest {

    @Test
    void settleBaseUsesEffectiveAmountWhenPresent() {
        Order order = new Order();
        order.setAmount(new BigDecimal("100.00"));
        order.setEffectiveAmount(new BigDecimal("95.00"));
        assertEquals(0, OrderAmounts.settleBase(order).compareTo(new BigDecimal("95.00")));
    }

    @Test
    void settleBaseFallsBackToAmount() {
        Order order = new Order();
        order.setAmount(new BigDecimal("100.00"));
        assertEquals(0, OrderAmounts.settleBase(order).compareTo(new BigDecimal("100.00")));
    }

    @Test
    void settleBaseNullOrderIsZero() {
        assertEquals(0, OrderAmounts.settleBase(null).compareTo(BigDecimal.ZERO));
    }

    @Test
    void pointsBase_pureWechat_keepsSettleBase() {
        BigDecimal base = OrderAmounts.pointsBase(
                new BigDecimal("95.00"), new BigDecimal("100.00"), new BigDecimal("100.00"));
        assertEquals(0, base.compareTo(new BigDecimal("95.00")));
    }

    @Test
    void pointsBase_pureBalance_isZero() {
        BigDecimal base = OrderAmounts.pointsBase(
                new BigDecimal("95.00"), BigDecimal.ZERO, new BigDecimal("100.00"));
        assertEquals(0, base.compareTo(new BigDecimal("0.00")));
    }

    @Test
    void pointsBase_combo_scalesByWechatRatio() {
        // 结算基数 95，微信实付 70，订单额 100 → 66.50
        BigDecimal base = OrderAmounts.pointsBase(
                new BigDecimal("95.00"), new BigDecimal("70.00"), new BigDecimal("100.00"));
        assertEquals(0, base.compareTo(new BigDecimal("66.50")));
    }
}
