-- 充值满赠规则表：充值满 min_amount 元，赠送 gift_amount 元（进入余额）
CREATE TABLE `recharge_gift_rule` (
  `id` BIGINT NOT NULL AUTO_INCREMENT,
  `min_amount` DECIMAL(10,2) NOT NULL COMMENT '充值满多少元（含）',
  `gift_amount` DECIMAL(10,2) NOT NULL COMMENT '赠送金额（元）',
  `status` TINYINT NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  `sort_order` INT NOT NULL DEFAULT 0 COMMENT '排序（越小越靠前）',
  `deleted` TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除 0否 1是',
  `created_at` DATETIME NULL,
  `updated_at` DATETIME NULL,
  PRIMARY KEY (`id`),
  KEY `idx_recharge_gift_status_min` (`status`, `min_amount`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='充值满赠规则';

-- 充值单快照赠送金额：创建充值单时写入，之后规则变更不影响该单
ALTER TABLE `payment`
  ADD COLUMN `gift_amount` DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '充值赠送金额快照（仅 WALLET_RECHARGE 使用）';
