-- 首单折扣：支付成功时快照折扣率与返还金额，effective_amount 为统计/结算口径
ALTER TABLE `order`
  ADD COLUMN `is_first_order` tinyint NOT NULL DEFAULT 0 COMMENT '是否首单：1是 0否（支付成功时置位）',
  ADD COLUMN `first_order_rebate_rate` decimal(5,4) DEFAULT NULL COMMENT '首单折扣率快照',
  ADD COLUMN `first_order_rebate_amount` decimal(10,2) NOT NULL DEFAULT 0.00 COMMENT '首单返还金额',
  ADD COLUMN `first_order_rebate_clawed_amount` decimal(10,2) NOT NULL DEFAULT 0.00 COMMENT '首单返还已回收金额',
  ADD COLUMN `effective_amount` decimal(10,2) DEFAULT NULL COMMENT '折后金额(统计/结算口径)，NULL 表示同 amount',
  ADD KEY `idx_user_first_order` (`user_id`, `is_first_order`);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.first_order_rebate_enabled', '首单折扣开关', 'false', 'boolean', '订单配置',
       '开启后，用户第一笔非体验单订单支付成功时按比例返还到余额', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.first_order_rebate_enabled');

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.first_order_rebate_rate', '首单折扣率', '0.05', 'number', '订单配置',
       '0～0.5，如 0.05 表示 5%；超出范围视为关闭', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.first_order_rebate_rate');
