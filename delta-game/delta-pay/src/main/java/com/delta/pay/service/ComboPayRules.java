package com.delta.pay.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 组合支付纯计算：余额抵扣额、退款在微信与余额之间的分配。
 * 抵扣额由服务端计算，不信任前端传入的金额。
 */
public final class ComboPayRules {

    /** 微信侧至少留 0.01 元，避免出现 0 元的微信支付单 */
    public static final BigDecimal MIN_WECHAT = new BigDecimal("0.01");

    private ComboPayRules() {
    }

    /**
     * 抵扣拆分。a = min(可用余额, 订单额 − 0.01)，b = 订单额 − a。
     * 可用余额为 0，或订单额不足 0.01 可抵时，退化为整单微信支付。
     */
    public static Split deduct(BigDecimal orderAmount, BigDecimal available) {
        BigDecimal amount = money(orderAmount);
        BigDecimal avail = money(available);
        if (avail.signum() < 0) {
            avail = money(BigDecimal.ZERO);
        }
        BigDecimal maxDeduct = amount.subtract(MIN_WECHAT);
        if (maxDeduct.signum() <= 0 || avail.signum() <= 0) {
            return new Split(money(BigDecimal.ZERO), amount);
        }
        BigDecimal balanceDeduct = avail.min(maxDeduct);
        BigDecimal wechatPay = amount.subtract(balanceDeduct);
        return new Split(money(balanceDeduct), money(wechatPay));
    }

    /**
     * 退款先退微信，剩余再退余额。超出微信+余额已付总额时抛异常。
     */
    public static RefundSplit allocateRefund(BigDecimal refundAmount, BigDecimal wechatPaid, BigDecimal balancePaid) {
        BigDecimal refund = money(refundAmount);
        BigDecimal wechat = money(wechatPaid);
        BigDecimal balance = money(balancePaid);
        if (refund.signum() <= 0) {
            throw new IllegalArgumentException("退款金额必须大于0");
        }
        BigDecimal wechatRefund = refund.min(wechat);
        BigDecimal balanceRefund = refund.subtract(wechatRefund);
        if (balanceRefund.compareTo(balance) > 0) {
            throw new IllegalArgumentException("退款金额不可超过支付金额");
        }
        return new RefundSplit(money(wechatRefund), money(balanceRefund));
    }

    private static BigDecimal money(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /** 余额抵扣额 a 与微信支付额 b */
    public record Split(BigDecimal balanceDeduct, BigDecimal wechatPay) {
    }

    /** 一笔退款拆到微信和余额的金额 */
    public record RefundSplit(BigDecimal wechatRefund, BigDecimal balanceRefund) {
    }
}
