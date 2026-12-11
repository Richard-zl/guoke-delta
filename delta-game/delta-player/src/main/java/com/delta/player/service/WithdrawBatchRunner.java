package com.delta.player.service;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/**
 * 按提现单逐条执行，并汇总成功、跳过和失败的条数。
 * 某一条抛错只记失败，不影响后面的记录。
 */
public final class WithdrawBatchRunner {

    private WithdrawBatchRunner() {
    }

    public enum Outcome {
        SUCCESS,
        SKIPPED
    }

    /** 一批提现的处理结果。 */
    @Getter
    @AllArgsConstructor
    public static final class Counts {
        private final int successCount;
        private final int skippedCount;
        private final int failedCount;
    }

    @FunctionalInterface
    public interface ItemAction {
        Outcome apply(Long id);
    }

    public static Counts run(List<Long> ids, ItemAction action) {
        int success = 0;
        int skipped = 0;
        int failed = 0;
        if (ids != null) {
            for (Long id : ids) {
                try {
                    if (action.apply(id) == Outcome.SKIPPED) {
                        skipped++;
                    } else {
                        success++;
                    }
                } catch (RuntimeException ex) {
                    failed++;
                }
            }
        }
        return new Counts(success, skipped, failed);
    }
}
