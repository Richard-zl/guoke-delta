package com.delta.pay.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.delta.pay.entity.RechargeGiftRule;

import java.math.BigDecimal;
import java.util.List;

public interface RechargeGiftRuleService extends IService<RechargeGiftRule> {

    /** 启用中的规则，按 minAmount 升序 */
    List<RechargeGiftRule> listEnabled();

    /** 按充值金额计算赠送金额，未命中返回 0.00 */
    BigDecimal resolveGift(BigDecimal amount);

    /** 新增或修改规则（含金额与启用档位唯一性校验） */
    void saveRule(RechargeGiftRule rule);

    /** 启用或停用规则（启用时校验档位唯一性） */
    void changeStatus(Long id, Integer status);
}
