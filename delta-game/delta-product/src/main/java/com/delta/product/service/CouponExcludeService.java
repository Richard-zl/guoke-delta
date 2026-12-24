package com.delta.product.service;

import com.delta.product.entity.Product;

/**
 * 折扣券/优惠券商品分类黑名单服务
 */
public interface CouponExcludeService {

    /** 系统配置键：折扣券分类黑名单（逗号分隔的分类ID） */
    String CONFIG_EXCLUDE_CATEGORY_IDS = "order.coupon_exclude_category_ids";

    /**
     * 判断商品是否命中折扣券分类黑名单（包含已勾选分类及其所有子孙分类）
     */
    boolean isCouponExcluded(Product product);

    /**
     * 下单时校验：若商品命中黑名单且传入了优惠券，则抛出业务异常
     */
    void validateCouponAllowed(Product product, Long couponId);
}
