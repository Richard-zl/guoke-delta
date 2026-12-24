package com.delta.pay.service;

import com.delta.order.entity.Order;

import java.math.BigDecimal;

/**
 * 首单折扣：支付成功时判定并返还，退款时按比例回收。
 * 调用方需已持有该用户钱包锁（余额支付路径），或由本服务在微信回调/退款路径自行加锁。
 */
public interface FirstOrderRebateService {

    /** 符合首单条件时快照折扣并返还到余额。幂等。 */
    void applyIfEligible(Order order);

    /** 退款时按比例扣回首单返还。可用余额不足时抛异常，整笔退款取消。 */
    void clawbackOnRefund(Order order, BigDecimal refundAmount);

    /**
     * 与 {@link #clawbackOnRefund} 相同，但调用方已经持有该用户的钱包锁。
     * 组合支付退款会先把余额部分退回，再扣回首单返还，两步必须在同一把锁里完成。
     */
    void clawbackOnRefundHoldingLock(Order order, BigDecimal refundAmount);
}
