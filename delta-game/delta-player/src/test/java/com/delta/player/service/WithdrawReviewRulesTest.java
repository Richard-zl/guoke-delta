package com.delta.player.service;

import com.delta.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WithdrawReviewRulesTest {

    @Test
    void emptySelectionRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> WithdrawReviewRules.requireSelection(List.of()));
        assertEquals("请选择提现记录", ex.getMessage());
    }

    @Test
    void duplicateIdsHandledOnce() {
        assertEquals(List.of(2L, 1L), WithdrawReviewRules.distinctIds(Arrays.asList(2L, 1L, 2L, null)));
    }

    @Test
    void onlyPendingCanBeReviewed() {
        assertTrue(WithdrawReviewRules.pending("PENDING"));
        assertFalse(WithdrawReviewRules.pending("COMPLETED"));
        assertFalse(WithdrawReviewRules.pending(null));
    }

    @Test
    void approveReducesFrozenAndKeepsBalance() {
        WithdrawReviewRules.WalletEffect effect = WithdrawReviewRules.approve(
                new BigDecimal("80.00"), new BigDecimal("20.00"), new BigDecimal("20.00"));
        assertEquals(new BigDecimal("80.00"), effect.getBalance());
        assertEquals(new BigDecimal("0.00"), effect.getFrozen());
        assertEquals(new BigDecimal("-20.00"), effect.getFlowAmount());
    }

    @Test
    void rejectReturnsAmountToBalance() {
        WithdrawReviewRules.WalletEffect effect = WithdrawReviewRules.reject(
                new BigDecimal("80.00"), new BigDecimal("20.00"), new BigDecimal("20.00"));
        assertEquals(new BigDecimal("100.00"), effect.getBalance());
        assertEquals(new BigDecimal("0.00"), effect.getFrozen());
        assertEquals(new BigDecimal("20.00"), effect.getFlowAmount());
    }
}
