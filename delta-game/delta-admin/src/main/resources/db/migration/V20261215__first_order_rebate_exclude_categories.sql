-- 首单折扣分类黑名单：这些分类及其子分类不参与首单折扣，也不占用首单资格
INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.first_order_rebate_exclude_category_ids', '首单折扣分类黑名单', '', 'textarea', '订单配置',
       '勾选后，该分类及其子分类的订单不享受首单折扣，也不占用首单资格。未勾选的分类（含体验单）照常返还。', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.first_order_rebate_exclude_category_ids'
);

UPDATE `sys_config`
SET `remark` = '勾选后，该分类及其子分类的订单不享受首单折扣，也不占用首单资格。未勾选的分类（含体验单）照常返还。'
WHERE `config_key` = 'order.first_order_rebate_exclude_category_ids';
