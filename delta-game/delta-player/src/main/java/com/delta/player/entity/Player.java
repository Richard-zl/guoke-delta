package com.delta.player.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.delta.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("player")
public class Player extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String openid;
    private String nickname;
    private String avatar;
    private String realName;
    private String phone;
    private String skillTags;
    private String gameLevel;
    private String proofImages;
    private String serviceTypes;
    private BigDecimal avgRating;
    private Integer orderCount;
    private BigDecimal completeRate;
    private String status;
    /** 是否线下签约: 1-是 0-否 */
    private Integer offlineSigned;
    private String rejectReason;
    /** 打手入驻押金支付单号（金额以当时配置为准） */
    private String depositPaymentNo;
    private LocalDateTime frozenUntil;
    private LocalDateTime lastOnlineAt;
    private Integer isOnline;
    /** 语音介绍 URL */
    private String introVoiceUrl;
    /** 语音秒数 */
    private Integer introVoiceSeconds;
    /** 高光图库，逗号分隔，最多 9 张 */
    private String highlightImages;
    @TableLogic
    private Integer deleted;
    /** 是否已上墙（非 DB） */
    @TableField(exist = false)
    private Boolean onWall;

    /** 可提现余额（非DB字段） */
    @TableField(exist = false)
    private BigDecimal balance;
    /** 待入账（非DB字段） */
    @TableField(exist = false)
    private BigDecimal pendingBalance;
    /** 提现冻结金额（非DB字段） */
    @TableField(exist = false)
    private BigDecimal frozenAmount;
    /** 完成订单数（非DB字段） */
    @TableField(exist = false)
    private Integer completedOrders;
    /** 进行中订单数（非DB字段） */
    @TableField(exist = false)
    private Integer activeOrders;
    /** 综合工作状态（非DB字段） */
    @TableField(exist = false)
    private String workStatus;
    /** 待确认指派数（非DB字段） */
    @TableField(exist = false)
    private Integer pendingAssignedOrders;
    /** 最大并发接单数（非DB字段） */
    @TableField(exist = false)
    private Integer maxConcurrent;
}
