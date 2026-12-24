package com.delta.pay.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 首单折扣纯计算：折扣率解析、返还金额、退款回收。
 */
public final class FirstOrderRebateRules {

    private static final BigDecimal MAX_RATE = new BigDecimal("0.5");

    private FirstOrderRebateRules() {
    }

    /**
     * 解析折扣率。非数字、≤0 或 >0.5 视为关闭，返回 null。
     */
    public static BigDecimal parseRate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        BigDecimal rate;
        try {
            rate = new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (rate.signum() <= 0 || rate.compareTo(MAX_RATE) > 0) {
            return null;
        }
        return rate;
    }

    /** 解析分类 ID 列表。空白和非法片段忽略。 */
    public static Set<Long> parseCategoryIds(String raw) {
        Set<Long> ids = new LinkedHashSet<>();
        if (raw == null || raw.isBlank()) {
            return ids;
        }
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                long id = Long.parseLong(trimmed);
                if (id > 0) {
                    ids.add(id);
                }
            } catch (NumberFormatException ignored) {
                // 忽略非法片段
            }
        }
        return ids;
    }

    /** 返还金额 = amount × rate，两位小数 HALF_UP。金额或费率为空/非正时返回 0.00。 */
    public static BigDecimal rebate(BigDecimal amount, BigDecimal rate) {
        if (amount == null || rate == null || amount.signum() <= 0 || rate.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return amount.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 本次应回收金额。
     * 全额退款回收剩余全部；部分退款按 rebate × refundAmount / amount，不超过剩余可回收。
     */
    public static BigDecimal clawbackDue(BigDecimal amount, BigDecimal rebate, BigDecimal clawed, BigDecimal refundAmount) {
        BigDecimal rebateAmount = rebate == null ? BigDecimal.ZERO : rebate;
        BigDecimal already = clawed == null ? BigDecimal.ZERO : clawed;
        BigDecimal left = rebateAmount.subtract(already);
        if (left.signum() <= 0 || refundAmount == null || refundAmount.signum() <= 0
                || amount == null || amount.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        if (refundAmount.compareTo(amount) >= 0) {
            return left.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal proportional = rebateAmount.multiply(refundAmount)
                .divide(amount, 2, RoundingMode.HALF_UP);
        BigDecimal due = proportional.min(left);
        return due.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
