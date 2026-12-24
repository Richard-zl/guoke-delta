package com.delta.pay.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.delta.common.exception.BusinessException;
import com.delta.pay.entity.RechargeGiftRule;
import com.delta.pay.mapper.RechargeGiftRuleMapper;
import com.delta.pay.service.RechargeGiftRuleService;
import com.delta.pay.service.RechargeGiftRules;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class RechargeGiftRuleServiceImpl extends ServiceImpl<RechargeGiftRuleMapper, RechargeGiftRule>
        implements RechargeGiftRuleService {

    private static final int ENABLED = 1;
    private static final int DISABLED = 0;

    @Override
    public List<RechargeGiftRule> listEnabled() {
        return list(new LambdaQueryWrapper<RechargeGiftRule>()
                .eq(RechargeGiftRule::getStatus, ENABLED)
                .orderByAsc(RechargeGiftRule::getMinAmount));
    }

    @Override
    public BigDecimal resolveGift(BigDecimal amount) {
        return RechargeGiftRules.pick(listEnabled(), amount);
    }

    @Override
    public void saveRule(RechargeGiftRule rule) {
        if (rule == null) {
            throw new BusinessException("规则不能为空");
        }
        BigDecimal min = normalize(rule.getMinAmount());
        BigDecimal gift = normalize(rule.getGiftAmount());
        RechargeGiftRules.validateAmounts(min, gift);
        int status = rule.getStatus() == null ? ENABLED : rule.getStatus();
        if (status != ENABLED && status != DISABLED) {
            throw new BusinessException("状态不正确");
        }
        if (status == ENABLED) {
            ensureMinAmountUnique(min, rule.getId());
        }

        rule.setMinAmount(min);
        rule.setGiftAmount(gift);
        rule.setStatus(status);
        if (rule.getSortOrder() == null) {
            rule.setSortOrder(0);
        }
        if (rule.getId() == null) {
            save(rule);
        } else {
            requireExisting(rule.getId());
            updateById(rule);
        }
    }

    @Override
    public void changeStatus(Long id, Integer status) {
        RechargeGiftRule existing = requireExisting(id);
        if (status == null || (status != ENABLED && status != DISABLED)) {
            throw new BusinessException("状态不正确");
        }
        if (status == ENABLED) {
            ensureMinAmountUnique(existing.getMinAmount(), id);
        }
        RechargeGiftRule patch = new RechargeGiftRule();
        patch.setId(id);
        patch.setStatus(status);
        updateById(patch);
    }

    /** 启用中的规则里，同一充值门槛只能有一条 */
    private void ensureMinAmountUnique(BigDecimal minAmount, Long excludeId) {
        long count = count(new LambdaQueryWrapper<RechargeGiftRule>()
                .eq(RechargeGiftRule::getStatus, ENABLED)
                .eq(RechargeGiftRule::getMinAmount, minAmount)
                .ne(excludeId != null, RechargeGiftRule::getId, excludeId));
        if (count > 0) {
            throw new BusinessException("已存在相同充值门槛的启用规则：" + minAmount.toPlainString() + " 元");
        }
    }

    private RechargeGiftRule requireExisting(Long id) {
        RechargeGiftRule existing = id == null ? null : getById(id);
        if (existing == null) {
            throw new BusinessException("规则不存在");
        }
        return existing;
    }

    private BigDecimal normalize(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
