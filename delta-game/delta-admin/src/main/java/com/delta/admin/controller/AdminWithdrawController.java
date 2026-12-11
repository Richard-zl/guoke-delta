package com.delta.admin.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.delta.common.annotation.OpLog;
import com.delta.common.domain.PageQuery;
import com.delta.common.domain.R;
import com.delta.common.exception.BusinessException;
import com.delta.admin.dto.WithdrawBatchRequest;
import com.delta.admin.service.WithdrawBatchService;
import com.delta.admin.service.WithdrawItemService;
import com.delta.common.security.utils.SecurityUtils;
import com.delta.player.entity.Player;
import com.delta.player.entity.PlayerAccount;
import com.delta.player.entity.Withdraw;
import com.delta.player.service.PlayerAccountService;
import com.delta.player.service.PlayerService;
import com.delta.player.service.WithdrawBatchRunner;
import com.delta.player.service.WithdrawService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/withdraw")
@RequiredArgsConstructor
public class AdminWithdrawController {
    private final WithdrawService withdrawService;
    private final PlayerService playerService;
    private final PlayerAccountService playerAccountService;
    private final WithdrawItemService withdrawItemService;
    private final WithdrawBatchService withdrawBatchService;

    @GetMapping("/list")
    public R<Page<Withdraw>> list(PageQuery query, @RequestParam(value = "status", required = false) String status) {
        Page<Withdraw> page = withdrawService.page(new Page<>(query.getPageNum(), query.getPageSize()),
                new LambdaQueryWrapper<Withdraw>().eq(status != null && !status.isEmpty(), Withdraw::getStatus, status)
                        .orderByDesc(Withdraw::getCreatedAt));
        // 填充打手信息和收款账户信息
        for (Withdraw w : page.getRecords()) {
            if (w.getPlayerId() != null) {
                Player player = playerService.getById(w.getPlayerId());
                if (player != null) {
                    w.setPlayerName(player.getNickname());
                    w.setPlayerRealName(player.getRealName());
                    w.setPlayerPhone(player.getPhone());
                }
            }
            if (w.getAccountId() != null) {
                PlayerAccount account = playerAccountService.getById(w.getAccountId());
                if (account != null) {
                    w.setAccountType(account.getType());
                    w.setAccountNo(account.getAccountNo());
                    w.setAccountName(account.getAccountName());
                    w.setQrcodeUrl(account.getQrcodeUrl());
                }
            }
        }
        return R.ok(page);
    }

    @OpLog(module = "withdraw", operation = "处理提现")
    @PutMapping("/{id}/process")
    public R<Void> process(@PathVariable Long id, @RequestBody Withdraw w) {
        WithdrawBatchRunner.Outcome outcome = withdrawItemService.approve(id, SecurityUtils.getUserId(),
                w.getProofImage(), w.getPayMethod(), w.getProcessedAt());
        if (outcome != WithdrawBatchRunner.Outcome.SUCCESS) {
            throw new BusinessException("提现记录不存在或已处理");
        }
        return R.ok();
    }

    @OpLog(module = "withdraw", operation = "拒绝提现")
    @PutMapping("/{id}/reject")
    public R<Void> reject(@PathVariable Long id, @RequestParam("reason") String reason) {
        WithdrawBatchRunner.Outcome outcome = withdrawItemService.reject(id, SecurityUtils.getUserId(), reason);
        if (outcome != WithdrawBatchRunner.Outcome.SUCCESS) {
            throw new BusinessException("提现记录不存在或已处理");
        }
        return R.ok();
    }

    /** 批量同意当前勾选的待审核提现，不要求打款凭证。 */
    @OpLog(module = "withdraw", operation = "批量同意提现")
    @PutMapping("/batch-approve")
    public R<WithdrawBatchRunner.Counts> batchApprove(@RequestBody WithdrawBatchRequest request) {
        return R.ok(withdrawBatchService.approve(request.getIds(), SecurityUtils.getUserId()));
    }

    /** 批量拒绝当前勾选的待审核提现，原因可以留空。 */
    @OpLog(module = "withdraw", operation = "批量拒绝提现")
    @PutMapping("/batch-reject")
    public R<WithdrawBatchRunner.Counts> batchReject(@RequestBody WithdrawBatchRequest request) {
        return R.ok(withdrawBatchService.reject(request.getIds(), SecurityUtils.getUserId(), request.getReason()));
    }
}
