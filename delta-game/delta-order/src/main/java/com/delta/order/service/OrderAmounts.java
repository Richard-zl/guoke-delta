package com.delta.order.service;

import com.delta.order.entity.Order;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 订单金额口径。结算基数优先用折后金额，历史订单 effectiveAmount 为空时回落到实付。
 */
public final class OrderAmounts {

    private OrderAmounts() {
    }

    public static BigDecimal settleBase(Order order) {
        if (order == null) {
            return BigDecimal.ZERO;
        }
        if (order.getEffectiveAmount() != null) {
            return order.getEffectiveAmount();
        }
        return order.getAmount() == null ? BigDecimal.ZERO : order.getAmount();
    }

    /**
     * 积分基数 = 结算基数 × 微信实付 / 订单额。
     * 纯余额（微信实付为 0）返回 0；纯微信时比例为 1，结果等于结算基数。
     */
    public static BigDecimal pointsBase(BigDecimal settleBase, BigDecimal wechatPaid, BigDecimal orderAmount) {
        if (settleBase == null || wechatPaid == null || orderAmount == null
                || settleBase.signum() <= 0 || wechatPaid.signum() <= 0 || orderAmount.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return settleBase.multiply(wechatPaid).divide(orderAmount, 2, RoundingMode.HALF_UP);
    }
}
