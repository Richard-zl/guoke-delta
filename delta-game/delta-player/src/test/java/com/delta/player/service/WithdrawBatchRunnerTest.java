package com.delta.player.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WithdrawBatchRunnerTest {

    @Test
    void skippedAndFailedAreCountedSeparately() {
        WithdrawBatchRunner.Counts counts = WithdrawBatchRunner.run(List.of(1L, 2L, 3L), id -> {
            if (id == 2L) {
                return WithdrawBatchRunner.Outcome.SKIPPED;
            }
            return WithdrawBatchRunner.Outcome.SUCCESS;
        });
        assertEquals(2, counts.getSuccessCount());
        assertEquals(1, counts.getSkippedCount());
        assertEquals(0, counts.getFailedCount());
    }

    @Test
    void oneFailureDoesNotStopLaterItems() {
        WithdrawBatchRunner.Counts counts = WithdrawBatchRunner.run(List.of(1L, 2L, 3L), id -> {
            if (id == 2L) {
                throw new IllegalStateException("余额更新失败");
            }
            return WithdrawBatchRunner.Outcome.SUCCESS;
        });
        assertEquals(2, counts.getSuccessCount());
        assertEquals(0, counts.getSkippedCount());
        assertEquals(1, counts.getFailedCount());
    }
}
