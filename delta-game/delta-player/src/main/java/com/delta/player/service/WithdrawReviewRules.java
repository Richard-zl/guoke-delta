package com.delta.player.service;

import com.delta.common.exception.BusinessException;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 提现审核的纯规则：哪些单能处理，以及同意、拒绝后钱包怎么变。
 */
public final class WithdrawReviewRules {

    private WithdrawReviewRules() {
    }

    /** 同意或拒绝后的钱包结果。flowAmount 是写入流水的金额。 */
    @Getter
    @AllArgsConstructor
    public static final class WalletEffect {
        private final BigDecimal balance;
        private final BigDecimal frozen;
        private final BigDecimal flowAmount;
    }

    /** 去掉空单号并去重，保留第一次出现的顺序。 */
    public static List<Long> distinctIds(List<Long> ids) {
        LinkedHashSet<Long> distinct = new LinkedHashSet<>();
        if (ids != null) {
            for (Long id : ids) {
                if (id != null) {
                    distinct.add(id);
                }
            }
        }
        return new ArrayList<>(distinct);
    }

    /** 没有可处理的提现单时拒绝提交。 */
    public static void requireSelection(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException("请选择提现记录");
        }
    }

    /** 只有待审核的提现可以同意或拒绝。 */
    public static boolean pending(String status) {
        return "PENDING".equals(status);
    }

    /** 同意打款：冻结减少，可提现余额不动，流水记负数。 */
    public static WalletEffect approve(BigDecimal balance, BigDecimal frozen, BigDecimal amount) {
        return new WalletEffect(balance, frozen.subtract(amount), amount.negate());
    }

    /** 拒绝提现：冻结减少，金额退回可提现余额，流水记正数。 */
    public static WalletEffect reject(BigDecimal balance, BigDecimal frozen, BigDecimal amount) {
        return new WalletEffect(balance.add(amount), frozen.subtract(amount), amount);
    }
}
