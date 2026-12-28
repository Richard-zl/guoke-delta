INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'trial.root_category_id', '体验单根分类ID', '0', 'number', '订单配置', '超值体验单根分类ID，其下所有子分类商品均视为体验单', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'trial.root_category_id'
);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'trial.limit_period', '体验单限购周期', '1', 'select', '订单配置',
       '[{"label":"不限购","value":"0"},{"label":"1天1单","value":"1"},{"label":"2天1单","value":"2"},{"label":"一周1单","value":"7"},{"label":"一月1单","value":"30"}]',
       NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'trial.limit_period'
);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'trial.additional_category_ids', '体验单额外分类ID', '', 'text', '订单配置',
       '逗号分隔的商品分类ID；当分类未挂在体验单根分类下时，在此补充', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'trial.additional_category_ids'
);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'member.discount_exclude_category_ids', '会员折扣排除分类ID', '', 'text', '会员配置',
       '逗号分隔的分类ID，其下所有子分类商品不享受会员等级折扣（如任务、定制单）', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'member.discount_exclude_category_ids'
);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'member.points_migrated_x7', '历史积分已×7迁移', '1', 'boolean', '会员配置',
       '幂等标记，勿手动改为0后重复执行迁移脚本', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'member.points_migrated_x7'
);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'settlement.delay_days', '结算延迟入账天数', '5', 'number', '结算配置', '用户确认后满N天转入可提现', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `config_key` = 'settlement.delay_days');

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'withdraw.time_windows', '提现时间窗口',
       '[{"startDow":2,"startTime":"12:00","endDow":3,"endTime":"12:00"},{"startDow":6,"startTime":"12:00","endDow":7,"endTime":"12:00"}]',
       'text', '提现配置', 'JSON数组，dow:1=周一..7=周日，区间左闭右开', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `config_key` = 'withdraw.time_windows');

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'settlement.offline_player_rate', '线下打手到手比例', '0.7', 'text', '结算配置',
       '0~1之间的小数，线下签约打手按订单金额乘该比例结算', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'settlement.offline_player_rate'
);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.first_order_rebate_enabled', '首单折扣开关', 'false', 'boolean', '订单配置',
       '开启后，用户第一笔非体验单订单支付成功时按比例返还到余额', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.first_order_rebate_enabled');

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.first_order_rebate_rate', '首单折扣率', '0.05', 'number', '订单配置',
       '0～0.5，如 0.05 表示 5%；超出范围视为关闭', NOW(), NOW()
WHERE NOT EXISTS (SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.first_order_rebate_rate');

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.first_order_rebate_exclude_category_ids', '首单折扣分类黑名单', '', 'textarea', '订单配置',
       '勾选后，该分类及其子分类的订单不享受首单折扣，也不占用首单资格。未勾选的分类（含体验单）照常返还。', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.first_order_rebate_exclude_category_ids'
);

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.coupon_exclude_category_ids', '折扣券分类黑名单', '', 'textarea', '订单配置',
       '勾选后，该分类及其子分类的商品不可使用优惠券/折扣券。', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.coupon_exclude_category_ids'
);

INSERT INTO `sys_config` (config_key, config_name, config_value, value_type, config_group) VALUES
('site_name','平台名称','游戏服务平台','text','站点配置'),
('site_subtitle','平台副标题','','text','站点配置'),
('site_logo','平台标志','','image','站点配置'),
('site_admin_title','后台标题','管理后台','text','站点配置'),
('settlement.commission_rate','平台抽成比例','0.2','number','结算配置'),
('withdraw.min_amount','最低提现金额','10','number','提现配置'),
('withdraw.max_daily_count','每日提现次数','3','number','提现配置'),
('order.auto_confirm_hours','自动确认小时数','48','number','订单配置'),
('order.pay_deadline_minutes','支付时限（分钟）','30','number','订单配置'),
('order.max_active_per_player','打手并发接单上限','1','number','订单配置'),
('player.deposit_required','是否收取押金','true','boolean','打手配置'),
('player.deposit_amount','入驻押金','100','number','打手配置'),
('sms.aliyun.enabled','启用阿里云短信提醒','false','boolean','短信配置'),
('sms.aliyun.template_code.cs_message_reminder','消息提醒模板 Code','','text','短信配置'),
('sms.aliyun.template_code.player_finish_order','通知老板结单模板 Code','','text','短信配置'),
('sms.aliyun.template_code.player_order_assigned','打手被指派模板 Code','','text','短信配置'),
('sms.aliyun.template_code.player_teammate_invited','打手被邀请模板 Code','','text','短信配置');
