package com.delta.user.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.delta.user.entity.Wallet;
import com.delta.user.mapper.WalletMapper;
import com.delta.user.service.WalletService;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;

@Service
public class WalletServiceImpl extends ServiceImpl<WalletMapper, Wallet> implements WalletService {

    @Override
    public Wallet getByUserId(Long userId) {
        return getOne(new LambdaQueryWrapper<Wallet>().eq(Wallet::getUserId, userId));
    }

    @Override
    public void initWallet(Long userId) {
        Wallet wallet = new Wallet();
        wallet.setUserId(userId);
        wallet.setBalance(BigDecimal.ZERO);
        wallet.setFrozenAmount(BigDecimal.ZERO);
        save(wallet);
    }

    @Override
    public boolean freeze(Long userId, BigDecimal amt) {
        return baseMapper.freeze(userId, amt) > 0;
    }

    @Override
    public boolean unfreeze(Long userId, BigDecimal amt) {
        return baseMapper.unfreeze(userId, amt) > 0;
    }

    @Override
    public boolean deductFrozen(Long userId, BigDecimal amt) {
        return baseMapper.deductFrozen(userId, amt) > 0;
    }

    @Override
    public boolean deductAvailable(Long userId, BigDecimal amt) {
        return baseMapper.deductAvailable(userId, amt) > 0;
    }

    @Override
    public boolean credit(Long userId, BigDecimal amt) {
        return baseMapper.credit(userId, amt) > 0;
    }

    @Override
    public boolean deductUpTo(Long userId, BigDecimal amt) {
        return baseMapper.deductUpTo(userId, amt) > 0;
    }
}
