-- 组合支付：余额支付单指向同一组里的微信支付单
ALTER TABLE `payment`
  ADD COLUMN `related_payment_id` bigint DEFAULT NULL COMMENT '组合支付：余额部分指向对应的微信支付单',
  ADD KEY `idx_payment_related` (`related_payment_id`);
