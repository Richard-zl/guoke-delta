package com.delta.pay.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.delta.pay.entity.Payment;

public interface PaymentService extends IService<Payment> {
    Payment createWxPayment(Long orderId, Long userId);
    Payment createBalancePayment(Long orderId, Long userId);
    /**
     * 预创建组合支付：冻结余额抵扣额，并生成微信支付单（金额为剩余部分）。
     * 可用余额不足以抵扣时退化为普通微信支付单。
     */
    Payment prepareComboPayment(Long orderId, Long userId);
    /** 释放该订单支付中的组合支付：解冻余额，并关闭仍在支付中的微信单。 */
    void releaseComboPayment(Long orderId, String reason);
    /** 创建打手入驻押金支付（金额来自 sys_config: player.deposit_amount），返回Payment含paymentNo */
    Payment createPlayerDepositPayment(Long userId);
    /** 创建用户余额充值单（待支付）。金额由服务端校验，后续只走服务号 H5 支付。 */
    Payment createWalletRechargePayment(Long userId, java.math.BigDecimal amount);
    /** 校验充值单仍待支付且归属当前用户，供 H5 预下单使用。 */
    Payment requirePayingRecharge(Long paymentId, Long userId);
    /** 校验打手押金支付是否有效（已支付、金额匹配当前配置、归属当前用户） */
    boolean verifyPlayerDepositPayment(String paymentNo, Long userId);
    void handleWxPayV3Notify(String jsonData, String serial, String nonce, String timestamp, String signature);
    void refund(Long paymentId, java.math.BigDecimal refundAmount, String reason);
    void refundByOrderId(Long orderId, String reason);
    /** 按订单退指定金额。没有已支付记录或金额不合法时抛异常，退款后订单结束为已退款。 */
    void refundByOrderId(Long orderId, java.math.BigDecimal refundAmount, String reason);
}
