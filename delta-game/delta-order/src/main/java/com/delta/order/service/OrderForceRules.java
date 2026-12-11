package com.delta.order.service;

import java.math.BigDecimal;
import java.util.Set;

/**
 * 后台强制改派、强制退款的状态和金额判断。
 * 只覆盖订单进行阶段，争议、仲裁和终态不在范围内。
 */
public final class OrderForceRules {

    /** 允许强制操作的状态。 */
    public static final Set<String> FORCE_STATUSES = Set.of(
            "PAID", "ASSIGNED", "ACCEPTED", "WAITING_TEAMMATE", "IN_PROGRESS", "COMPLETED");

    /** 这两个状态的改派直接走现有指派，不用先清空打手。 */
    private static final Set<String> DIRECT_ASSIGN = Set.of("PAID", "ASSIGNED");

    private OrderForceRules() {
    }

    /** 当前状态能否强制改派，不能时返回原因。 */
    public static String reassignAllowed(String status) {
        return FORCE_STATUSES.contains(status) ? null : "当前状态不允许改派";
    }

    /** 改派前是否要先清空打手、退回待接单。 */
    public static boolean needsReset(String status) {
        return FORCE_STATUSES.contains(status) && !DIRECT_ASSIGN.contains(status);
    }

    /** 当前状态和金额能否强制退款，不能时返回原因。 */
    public static String refundAllowed(String status, BigDecimal amount, BigDecimal paidAmount) {
        if (!FORCE_STATUSES.contains(status)) {
            return "当前状态不允许退款";
        }
        if (amount == null || amount.signum() <= 0) {
            return "退款金额必须大于0";
        }
        BigDecimal paid = paidAmount == null ? BigDecimal.ZERO : paidAmount;
        if (amount.compareTo(paid) > 0) {
            return "退款金额不可超过订单金额";
        }
        return null;
    }
}
