package com.delta.product.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.delta.common.exception.BusinessException;
import com.delta.common.mapper.CrossModuleMapper;
import com.delta.product.entity.Category;
import com.delta.product.entity.Product;
import com.delta.product.service.CategoryService;
import com.delta.product.service.CouponExcludeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 折扣券/优惠券商品分类黑名单实现
 */
@Service
@RequiredArgsConstructor
public class CouponExcludeServiceImpl implements CouponExcludeService {

    private final CategoryService categoryService;
    private final CrossModuleMapper crossModuleMapper;

    @Override
    public boolean isCouponExcluded(Product product) {
        if (product == null || product.getCategoryId() == null) {
            return false;
        }
        return resolveExcludeCategoryIds().contains(product.getCategoryId());
    }

    @Override
    public void validateCouponAllowed(Product product, Long couponId) {
        if (couponId != null && isCouponExcluded(product)) {
            throw new BusinessException("该商品分类不可使用优惠券");
        }
    }

    /**
     * 解析黑名单分类ID集合：配置的根分类 + 所有子孙分类
     */
    private Set<Long> resolveExcludeCategoryIds() {
        Set<Long> roots = parseExcludeCategoryIds();
        if (roots.isEmpty()) {
            return roots;
        }
        Set<Long> ids = new HashSet<>(roots);
        List<Category> all = categoryService.list(
                new LambdaQueryWrapper<Category>().eq(Category::getDeleted, 0));
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Category category : all) {
                Long parentId = category.getParentId();
                if (parentId != null && parentId > 0 && ids.contains(parentId) && ids.add(category.getId())) {
                    changed = true;
                }
            }
        }
        return ids;
    }

    private Set<Long> parseExcludeCategoryIds() {
        String value = crossModuleMapper.selectConfigValue(CONFIG_EXCLUDE_CATEGORY_IDS);
        Set<Long> ids = new HashSet<>();
        if (value == null || value.isBlank()) {
            return ids;
        }
        for (String part : value.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ignored) {
                // 忽略非法配置项
            }
        }
        return ids;
    }
}
