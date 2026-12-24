package com.delta.product.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.delta.common.exception.BusinessException;
import com.delta.common.mapper.CrossModuleMapper;
import com.delta.product.entity.Category;
import com.delta.product.entity.Product;
import com.delta.product.service.CategoryService;
import com.delta.product.service.CouponExcludeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CouponExcludeServiceImplTest {

    @Mock
    private CategoryService categoryService;
    @Mock
    private CrossModuleMapper crossModuleMapper;

    private CouponExcludeServiceImpl couponExcludeService;

    @BeforeEach
    void setUp() {
        couponExcludeService = new CouponExcludeServiceImpl(categoryService, crossModuleMapper);
    }

    @Test
    void emptyConfigAllowsAllCategories() {
        when(crossModuleMapper.selectConfigValue(CouponExcludeService.CONFIG_EXCLUDE_CATEGORY_IDS)).thenReturn("");

        Product product = new Product();
        product.setCategoryId(10L);

        assertFalse(couponExcludeService.isCouponExcluded(product));
        assertDoesNotThrow(() -> couponExcludeService.validateCouponAllowed(product, 1L));
    }

    @Test
    void configuredRootExcludesRootAndDescendants() {
        when(crossModuleMapper.selectConfigValue(CouponExcludeService.CONFIG_EXCLUDE_CATEGORY_IDS)).thenReturn("10, 20");
        when(categoryService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(
                category(10L, 0L),
                category(11L, 10L),
                category(12L, 11L),
                category(20L, 0L),
                category(30L, 0L)
        ));

        Product rootProduct = productWithCategory(10L);
        Product childProduct = productWithCategory(11L);
        Product grandChildProduct = productWithCategory(12L);
        Product normalProduct = productWithCategory(30L);

        assertTrue(couponExcludeService.isCouponExcluded(rootProduct));
        assertTrue(couponExcludeService.isCouponExcluded(childProduct));
        assertTrue(couponExcludeService.isCouponExcluded(grandChildProduct));
        assertFalse(couponExcludeService.isCouponExcluded(normalProduct));

        // 传入 couponId 时拦截，不传 couponId 时放行
        assertThrows(BusinessException.class, () -> couponExcludeService.validateCouponAllowed(grandChildProduct, 99L));
        assertDoesNotThrow(() -> couponExcludeService.validateCouponAllowed(grandChildProduct, null));
        assertDoesNotThrow(() -> couponExcludeService.validateCouponAllowed(normalProduct, 99L));
    }

    private Category category(Long id, Long parentId) {
        Category c = new Category();
        c.setId(id);
        c.setParentId(parentId);
        return c;
    }

    private Product productWithCategory(Long categoryId) {
        Product p = new Product();
        p.setCategoryId(categoryId);
        return p;
    }
}
