package com.delta.product.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.delta.product.entity.Product;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ProductMapper extends BaseMapper<Product> {

    /** 按商品ID单独查询富文本详情（配合 Product.detail 的 @TableField(select = false)） */
    @Select("SELECT detail FROM product WHERE id = #{id}")
    String selectDetail(@Param("id") Long id);
}
