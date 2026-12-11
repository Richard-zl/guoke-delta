-- 投诉「投诉成立 人工处理」：记录资金人工处理的备注与完成状态，避免漏处理
ALTER TABLE `complaint`
    ADD COLUMN `manual_status` varchar(20) DEFAULT NULL COMMENT '人工处理状态: PENDING-待处理 DONE-已完成, 仅result=MANUAL时有值' AFTER `player_penalty`,
    ADD COLUMN `manual_remark` varchar(500) DEFAULT NULL COMMENT '人工处理备注(如: 主打手扣X、副打手扣Y、老板补Z)' AFTER `manual_status`,
    ADD COLUMN `manual_done_at` datetime DEFAULT NULL COMMENT '人工处理完成时间' AFTER `manual_remark`,
    ADD COLUMN `manual_operator_id` bigint DEFAULT NULL COMMENT '确认人工处理完成的操作人ID' AFTER `manual_done_at`,
    ADD KEY `idx_manual_status` (`manual_status`);
ƒ