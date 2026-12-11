-- 打手线下签约标记：1 线下，0 线上
ALTER TABLE `player`
    ADD COLUMN `offline_signed` tinyint NOT NULL DEFAULT 0 COMMENT '是否线下签约: 1-是 0-否' AFTER `status`;

-- 线下打手到手比例，0~1 之间的小数
INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'settlement.offline_player_rate', '线下打手到手比例', '0.7', 'text', '结算配置',
       '0~1之间的小数，线下签约打手按订单金额乘该比例结算', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'settlement.offline_player_rate'
);

-- 订单参与记录上的线下服务费，供对账
ALTER TABLE `order_player`
    ADD COLUMN `offline_service_fee` decimal(10,2) DEFAULT NULL COMMENT '线下服务费' AFTER `settle_amount`;
