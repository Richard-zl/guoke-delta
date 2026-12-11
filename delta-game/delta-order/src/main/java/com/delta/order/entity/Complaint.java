package com.delta.order.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.delta.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("complaint")
public class Complaint extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long orderId;
    private Long userId;
    private Long playerId;
    private String type;
    private String content;
    private String images;
    private String expectedResult;
    private String status;
    private String result;
    private BigDecimal refundAmount;
    private String resultReason;
    private String playerPenalty;
    /** 人工处理状态：PENDING 待处理 / DONE 已完成（仅 result=MANUAL 时有值） */
    private String manualStatus;
    /** 人工处理备注（如：主打手扣X、副打手扣Y、老板补Z） */
    private String manualRemark;
    /** 人工处理完成时间 */
    private LocalDateTime manualDoneAt;
    /** 确认人工处理完成的操作人 */
    private Long manualOperatorId;
    private Long operatorId;
    private LocalDateTime resolvedAt;
    private String appealReason;
    private String appealImages;
    private String appealResult;
    private Long appealOperatorId;
    private LocalDateTime appealResolvedAt;
    /** 客服查看时间（未读红点：未查看的待处理投诉） */
    private LocalDateTime csReadAt;
}
