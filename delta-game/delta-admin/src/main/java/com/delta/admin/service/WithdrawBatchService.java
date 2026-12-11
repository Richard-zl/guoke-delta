package com.delta.admin.service;

import com.delta.player.service.WithdrawBatchRunner;
import com.delta.player.service.WithdrawReviewRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 批量审核提现。逐条调用独立事务，一条失败不影响其他条。
 */
@Service
@RequiredArgsConstructor
public class WithdrawBatchService {
    private final WithdrawItemService itemService;

    /** 批量同意。不记录凭证，打款时间用当前时间。 */
    public WithdrawBatchRunner.Counts approve(List<Long> ids, Long operatorId) {
        List<Long> distinct = WithdrawReviewRules.distinctIds(ids);
        WithdrawReviewRules.requireSelection(distinct);
        return WithdrawBatchRunner.run(distinct,
                id -> itemService.approve(id, operatorId, null, null, null));
    }

    /** 批量拒绝。同一个原因应用到全部勾选记录，原因可以留空。 */
    public WithdrawBatchRunner.Counts reject(List<Long> ids, Long operatorId, String reason) {
        List<Long> distinct = WithdrawReviewRules.distinctIds(ids);
        WithdrawReviewRules.requireSelection(distinct);
        return WithdrawBatchRunner.run(distinct, id -> itemService.reject(id, operatorId, reason));
    }
}
