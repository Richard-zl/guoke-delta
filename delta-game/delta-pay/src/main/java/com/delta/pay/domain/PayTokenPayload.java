package com.delta.pay.domain;

/**
 * payToken 校验通过后解出的载荷。
 * 仅承载签发时写入的身份信息，不代表订单当前状态（订单状态由调用方另行查询）。
 * 充值单把 paymentId 放在 orderId 字段，并用 bizType=RECHARGE 与订单支付区分。
 */
public record PayTokenPayload(Long orderId, Long userId, long exp, String jti, String bizType) {

    public static final String BIZ_ORDER = "ORDER";
    public static final String BIZ_RECHARGE = "RECHARGE";

    public PayTokenPayload(Long orderId, Long userId, long exp, String jti) {
        this(orderId, userId, exp, jti, BIZ_ORDER);
    }
}
