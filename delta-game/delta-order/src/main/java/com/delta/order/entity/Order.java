package com.delta.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("`order`")
public class Order {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private Long userId;
    private Long productId;
    private String productName;
    private String specInfo;
    private BigDecimal amount;
    /** 购买数量 */
    private Integer quantity;
    /** 下单单价快照(含规格价) */
    private BigDecimal unitPrice;
    /** 选中的规格选项ID */
    private Long variantId;
    /** 规格名快照 */
    private String variantName;
    /** 下单原价（等级折/券折前） */
    private BigDecimal originalAmount;
    /** 会员折扣率快照（1.00 表示未打折） */
    private BigDecimal memberDiscountRate;
    /** 会员折扣减免金额 */
    private BigDecimal memberDiscountAmount;
    /** 会员等级名称快照 */
    private String memberLevelName;
    /** 优惠券抵扣金额 */
    private BigDecimal couponDiscountAmount;
    private BigDecimal commissionRate;
    private String gameAccount;
    private String contact;
    private String remark;
    private String extraFields;
    private Integer requiredPlayerCount;
    private Long designatedPlayerId;
    private Long playerId;

    /**
     * 第二个打手ID
     */
    private Long playerId2;

    private String status;
    private LocalDateTime payDeadline;
    private LocalDateTime assignTime;
    private LocalDateTime acceptTime;
    private LocalDateTime teammateDeadline;
    private LocalDateTime startTime;
    private LocalDateTime completeTime;
    private LocalDateTime confirmTime;
    private LocalDateTime autoConfirmDeadline;
    private Integer settled;
    private BigDecimal settleAmount;
    private LocalDateTime settleTime;
    /** 预计入账时间；settled=2 时有效 */
    private LocalDateTime settleAvailableAt;
    /** 确认时的转介绍打手；没有介绍关系时为空 */
    private Long referralPlayerId;
    /** 确认时的介绍比例 */
    private BigDecimal referralRate;
    /** 实际介绍费 */
    private BigDecimal referralAmount;
    /** 已扣回的介绍费 */
    private BigDecimal referralClawedAmount;
    /** 是否首单：1 是 0 否（支付成功时置位） */
    private Integer isFirstOrder;
    /** 首单折扣率快照 */
    private BigDecimal firstOrderRebateRate;
    /** 首单返还金额 */
    private BigDecimal firstOrderRebateAmount;
    /** 首单返还已回收金额（按应回收记账） */
    private BigDecimal firstOrderRebateClawedAmount;
    /** 折后金额（统计/结算口径），NULL 表示同 amount */
    private BigDecimal effectiveAmount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /**
     * 使用的优惠券ID
     */
    private Long userCouponId;

    /** 优惠券名称（非DB字段） */
    @TableField(exist = false)
    private String couponName;

    /** 优惠券类型（非DB字段） */
    @TableField(exist = false)
    private String couponType;

    /** 优惠券折扣率（非DB字段），9.5 折为 0.95 */
    @TableField(exist = false)
    private BigDecimal couponDiscountRate;

    /** 打手昵称（非DB字段，列表展示用） */
    @TableField(exist = false)
    private String playerName;

    /** 第二个打手名称（非DB字段） */
    @TableField(exist = false)
    private String playerName2;

    /** 打手头像（非DB字段，列表展示用） */
    @TableField(exist = false)
    private String playerAvatar;
    /** 用户昵称（非DB字段，打手端展示用） */
    @TableField(exist = false)
    private String userNickname;
    /** 用户头像（非DB字段，打手端展示用） */
    @TableField(exist = false)
    private String userAvatar;
    /** 队友列表（非DB字段，详情展示用） */
    @TableField(exist = false)
    private List<OrderPlayer> teammates;

    /** 是否有待审核退款申请（非DB字段） */
    @TableField(exist = false)
    private Boolean refundPending;

    /** 一级分类名（非DB字段，派单文案「类型」） */
    @TableField(exist = false)
    private String categoryName;

    /** 平台/子分类名（非DB字段，派单文案「平台」） */
    @TableField(exist = false)
    private String platformName;

    /** 定制专区派单时详情留空 */
    @TableField(exist = false)
    private Boolean dispatchDetailBlank;

    /** 微信支付金额（非DB字段，仅详情展示） */
    @TableField(exist = false)
    private BigDecimal wechatPaidAmount;

    /** 余额支付金额（非DB字段，仅详情展示） */
    @TableField(exist = false)
    private BigDecimal balancePaidAmount;
}