package com.delta.admin.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.delta.common.event.BusinessEvent;
import com.delta.pay.service.TransactionService;
import com.delta.player.entity.PlayerWallet;
import com.delta.player.entity.Withdraw;
import com.delta.player.service.PlayerWalletService;
import com.delta.player.service.WithdrawBatchRunner;
import com.delta.player.service.WithdrawReviewRules;
import com.delta.player.service.WithdrawService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 单条提现审核。每条使用独立事务，供单条接口和批量循环调用。
 */
@Service
@RequiredArgsConstructor
public class WithdrawItemService {
    private final WithdrawService withdrawService;
    private final PlayerWalletService playerWalletService;
    private final TransactionService transactionService;
    private final ApplicationEventPublisher eventPublisher;

    /** 同意打款。凭证、备注和时间都可以空，时间为空时用当前时间。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public WithdrawBatchRunner.Outcome approve(Long id, Long operatorId, String proofImage,
                                                String payMethod, LocalDateTime processedAt) {
        Withdraw withdraw = withdrawService.getById(id);
        if (withdraw == null || !WithdrawReviewRules.pending(withdraw.getStatus())) {
            return WithdrawBatchRunner.Outcome.SKIPPED;
        }
        Withdraw patch = new Withdraw();
        patch.setStatus("COMPLETED");
        patch.setPayMethod(payMethod);
        patch.setProofImage(proofImage);
        patch.setProcessedBy(operatorId);
        patch.setProcessedAt(processedAt != null ? processedAt : LocalDateTime.now());
        boolean updated = withdrawService.update(patch, new LambdaUpdateWrapper<Withdraw>()
                .eq(Withdraw::getId, id)
                .eq(Withdraw::getStatus, "PENDING"));
        if (!updated) {
            return WithdrawBatchRunner.Outcome.SKIPPED;
        }
        settle(withdraw, true, null);
        eventPublisher.publishEvent(new BusinessEvent(this, "WITHDRAW_COMPLETED",
                "PLAYER", withdraw.getPlayerId(), withdraw.getId(),
                "提现已完成，金额 " + withdraw.getAmount() + " 元，请查看打款凭证"));
        return WithdrawBatchRunner.Outcome.SUCCESS;
    }

    /** 拒绝提现，并把金额退回可提现余额。原因可以留空。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public WithdrawBatchRunner.Outcome reject(Long id, Long operatorId, String reason) {
        Withdraw withdraw = withdrawService.getById(id);
        if (withdraw == null || !WithdrawReviewRules.pending(withdraw.getStatus())) {
            return WithdrawBatchRunner.Outcome.SKIPPED;
        }
        Withdraw patch = new Withdraw();
        patch.setStatus("REJECTED");
        patch.setRejectReason(reason);
        patch.setProcessedBy(operatorId);
        patch.setProcessedAt(LocalDateTime.now());
        boolean updated = withdrawService.update(patch, new LambdaUpdateWrapper<Withdraw>()
                .eq(Withdraw::getId, id)
                .eq(Withdraw::getStatus, "PENDING"));
        if (!updated) {
            return WithdrawBatchRunner.Outcome.SKIPPED;
        }
        settle(withdraw, false, reason);
        eventPublisher.publishEvent(new BusinessEvent(this, "WITHDRAW_REJECTED",
                "PLAYER", withdraw.getPlayerId(), withdraw.getId(),
                "提现被拒绝，原因：" + reason + "，资金已退回余额"));
        return WithdrawBatchRunner.Outcome.SUCCESS;
    }

    /** 按同意或拒绝更新钱包并写流水。没有钱包时只改提现状态。 */
    private void settle(Withdraw withdraw, boolean approved, String reason) {
        PlayerWallet wallet = playerWalletService.getByPlayerId(withdraw.getPlayerId());
        if (wallet == null) {
            return;
        }
        BigDecimal balanceBefore = wallet.getBalance();
        WithdrawReviewRules.WalletEffect effect = approved
                ? WithdrawReviewRules.approve(wallet.getBalance(), wallet.getFrozenAmount(), withdraw.getAmount())
                : WithdrawReviewRules.reject(wallet.getBalance(), wallet.getFrozenAmount(), withdraw.getAmount());
        wallet.setFrozenAmount(effect.getFrozen());
        if (!approved) {
            wallet.setBalance(effect.getBalance());
        }
        playerWalletService.updateById(wallet);
        if (approved) {
            transactionService.record("WITHDRAW_COMPLETE", "PLAYER", withdraw.getPlayerId(),
                    effect.getFlowAmount(), balanceBefore, wallet.getBalance(),
                    null, null, withdraw.getId(), "提现完成");
        } else {
            transactionService.record("WITHDRAW_REJECT", "PLAYER", withdraw.getPlayerId(),
                    effect.getFlowAmount(), balanceBefore, wallet.getBalance(),
                    null, null, withdraw.getId(), "提现被拒绝，资金退回: " + reason);
        }
    }
}
