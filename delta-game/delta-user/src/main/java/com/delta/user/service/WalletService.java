package com.delta.user.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.delta.user.entity.Wallet;

import java.math.BigDecimal;

public interface WalletService extends IService<Wallet> {
    Wallet getByUserId(Long userId);
    void initWallet(Long userId);

    /** 原子冻结可用余额，成功返回 true */
    boolean freeze(Long userId, BigDecimal amt);

    /** 原子解冻，成功返回 true */
    boolean unfreeze(Long userId, BigDecimal amt);

    /** 原子扣除已冻结金额，成功返回 true */
    boolean deductFrozen(Long userId, BigDecimal amt);

    /** 原子扣除可用余额，余额不足返回 false */
    boolean deductAvailable(Long userId, BigDecimal amt);

    /** 原子增加余额，钱包不存在返回 false */
    boolean credit(Long userId, BigDecimal amt);

    /** 原子扣款，最多扣到 0 */
    boolean deductUpTo(Long userId, BigDecimal amt);
}
