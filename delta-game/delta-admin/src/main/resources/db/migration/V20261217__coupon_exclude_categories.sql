-- 折扣券/优惠券分类黑名单：这些分类及其子分类的商品不可使用优惠券/折扣券
INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'order.coupon_exclude_category_ids', '折扣券分类黑名单', '', 'textarea', '订单配置',
       '勾选后，该分类及其子分类的商品不可使用优惠券/折扣券。', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'order.coupon_exclude_category_ids'
);

UPDATE `sys_config`
SET `remark` = '勾选后，该分类及其子分类的商品不可使用优惠券/折扣券。'
WHERE `config_key` = 'order.coupon_exclude_category_ids';
