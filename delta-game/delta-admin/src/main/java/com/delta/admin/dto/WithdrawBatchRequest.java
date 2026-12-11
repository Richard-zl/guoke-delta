package com.delta.admin.dto;

import lombok.Data;

import java.util.List;

/** 批量同意或拒绝提现的请求。 */
@Data
public class WithdrawBatchRequest {
    private List<Long> ids;
    /** 批量拒绝的共同原因，可以留空。 */
    private String reason;
}
