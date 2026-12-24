package com.delta.pay.service;

import com.delta.common.exception.BusinessException;
import com.delta.pay.entity.RechargeGiftRule;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 充值满赠纯规则计算（无 IO，便于单测）。
 */
public final class RechargeGiftRules {

    private static final int ENABLED = 1;

    private RechargeGiftRules() {
    }

    /**
     * 找出命中的档位：启用且 minAmount ≤ amount 的规则中 minAmount 最大的一档。
     * 只取一档，不累加。
     */
    public static Optional<RechargeGiftRule> matched(List<RechargeGiftRule> rules, BigDecimal amount) {
        if (rules == null || amount == null) {
            return Optional.empty();
        }
        return rules.stream()
                .filter(Objects::nonNull)
                .filter(r -> Integer.valueOf(ENABLED).equals(r.getStatus()))
                .filter(r -> r.getMinAmount() != null && r.getGiftAmount() != null)
                .filter(r -> amount.compareTo(r.getMinAmount()) >= 0)
                .max(Comparator.comparing(RechargeGiftRule::getMinAmount));
    }

    /** 命中档的赠送金额；未命中返回 0.00 */
    public static BigDecimal pick(List<RechargeGiftRule> rules, BigDecimal amount) {
        return matched(rules, amount)
                .map(RechargeGiftRule::getGiftAmount)
                .map(g -> g.setScale(2, RoundingMode.HALF_UP))
                .orElse(BigDecimal.ZERO.setScale(2));
    }

    /**
     * 校验单条规则金额：min > 0、gift > 0、gift < min。
     */
    public static void validateAmounts(BigDecimal minAmount, BigDecimal giftAmount) {
        if (minAmount == null || minAmount.signum() <= 0) {
            throw new BusinessException("充值门槛必须大于0");
        }
        if (giftAmount == null || giftAmount.signum() <= 0) {
            throw new BusinessException("赠送金额必须大于0");
        }
        if (giftAmount.compareTo(minAmount) >= 0) {
            throw new BusinessException("赠送金额必须小于充值门槛");
        }
    }
}
