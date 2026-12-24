package com.delta.pay.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.delta.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 充值满赠规则：充值满 minAmount 元，赠送 giftAmount 元进入余额。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("recharge_gift_rule")
public class RechargeGiftRule extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 充值满多少元（含） */
    private BigDecimal minAmount;

    /** 赠送金额（元） */
    private BigDecimal giftAmount;

    /** 1 启用，0 停用 */
    private Integer status;

    /** 排序，越小越靠前 */
    private Integer sortOrder;

    @TableLogic
    private Integer deleted;
}
