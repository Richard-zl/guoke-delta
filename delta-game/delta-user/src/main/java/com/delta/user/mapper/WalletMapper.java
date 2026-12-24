package com.delta.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.delta.user.entity.Wallet;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface WalletMapper extends BaseMapper<Wallet> {

    /** 冻结可用余额。可用不足时影响行数为 0 */
    @Update("UPDATE wallet SET frozen_amount = frozen_amount + #{amt} " +
            "WHERE user_id = #{userId} AND balance - frozen_amount >= #{amt}")
    int freeze(@Param("userId") Long userId, @Param("amt") java.math.BigDecimal amt);

    /** 解冻。冻结额不足时影响行数为 0 */
    @Update("UPDATE wallet SET frozen_amount = frozen_amount - #{amt} " +
            "WHERE user_id = #{userId} AND frozen_amount >= #{amt}")
    int unfreeze(@Param("userId") Long userId, @Param("amt") java.math.BigDecimal amt);

    /** 扣掉已冻结金额（组合支付成功） */
    @Update("UPDATE wallet SET balance = balance - #{amt}, frozen_amount = frozen_amount - #{amt} " +
            "WHERE user_id = #{userId} AND frozen_amount >= #{amt} AND balance >= #{amt}")
    int deductFrozen(@Param("userId") Long userId, @Param("amt") java.math.BigDecimal amt);

    /** 扣可用余额（余额支付） */
    @Update("UPDATE wallet SET balance = balance - #{amt} " +
            "WHERE user_id = #{userId} AND balance - frozen_amount >= #{amt}")
    int deductAvailable(@Param("userId") Long userId, @Param("amt") java.math.BigDecimal amt);

    /** 增加余额 */
    @Update("UPDATE wallet SET balance = balance + #{amt} WHERE user_id = #{userId}")
    int credit(@Param("userId") Long userId, @Param("amt") java.math.BigDecimal amt);

    /** 最多扣到 0，返回实际影响行数（钱包不存在时为 0） */
    @Update("UPDATE wallet SET balance = balance - LEAST(balance, #{amt}) WHERE user_id = #{userId}")
    int deductUpTo(@Param("userId") Long userId, @Param("amt") java.math.BigDecimal amt);
}
