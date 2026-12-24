package com.delta.pay.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.delta.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("payment")
public class Payment extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String paymentNo;
    private Long orderId;
    private Long userId;
    /** 业务类型: ORDER-订单支付 PLAYER_DEPOSIT-打手押金 WALLET_RECHARGE-用户余额充值 */
    private String bizType;
    private BigDecimal amount;
    /** 充值赠送金额快照（仅 WALLET_RECHARGE 使用，创建充值单时写入，入账时另加到余额） */
    private BigDecimal giftAmount;
    private String payMethod;
    /** 支付渠道: MINIAPP-小程序 JSAPI / MP_H5-服务号 H5 JSAPI */
    private String payChannel;
    private String status;
    private String wxTransactionId;
    private String wxPrepayId;
    private BigDecimal refundAmount;
    private String refundNo;
    private String refundReason;
    private LocalDateTime refundTime;
    private LocalDateTime paidAt;
    /** 组合支付：余额部分指向对应的微信支付单 */
    private Long relatedPaymentId;
}
