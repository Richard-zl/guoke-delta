package com.delta.pay.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.delta.common.exception.BusinessException;
import com.delta.order.entity.Order;
import com.delta.order.service.OrderService;
import com.delta.pay.entity.Payment;
import com.delta.pay.mapper.PaymentMapper;
import com.delta.pay.service.FirstOrderRebateRules;
import com.delta.pay.service.FirstOrderRebateService;
import com.delta.pay.service.TransactionService;
import com.delta.product.entity.Category;
import com.delta.product.entity.Product;
import com.delta.product.service.CategoryService;
import com.delta.product.service.ProductService;
import com.delta.system.service.SysConfigService;
import com.delta.user.entity.Wallet;
import com.delta.user.service.WalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class FirstOrderRebateServiceImpl implements FirstOrderRebateService {

    private final SysConfigService sysConfigService;
    private final ProductService productService;
    private final CategoryService categoryService;
    private final OrderService orderService;
    private final PaymentMapper paymentMapper;
    private final WalletService walletService;
    private final TransactionService transactionService;
    private final StringRedisTemplate redisTemplate;

    @Override
    public void applyIfEligible(Order order) {
        if (order == null || order.getId() == null || order.getUserId() == null) {
            return;
        }
        if (!"true".equalsIgnoreCase(sysConfigService.getConfigValue("order.first_order_rebate_enabled", "false"))) {
            return;
        }
        BigDecimal rate = FirstOrderRebateRules.parseRate(
                sysConfigService.getConfigValue("order.first_order_rebate_rate", "0.05"));
        if (rate == null) {
            return;
        }
        Product product = order.getProductId() == null ? null : productService.getById(order.getProductId());
        if (isRebateExcluded(product)) {
            return;
        }
        if (!eligible(order)) {
            return;
        }
        BigDecimal rebate = FirstOrderRebateRules.rebate(order.getAmount(), rate);
        if (rebate.signum() <= 0) {
            return;
        }
        BigDecimal effective = order.getAmount().subtract(rebate);
        boolean marked = orderService.update(new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, order.getId())
                .eq(Order::getIsFirstOrder, 0)
                .set(Order::getIsFirstOrder, 1)
                .set(Order::getFirstOrderRebateRate, rate)
                .set(Order::getFirstOrderRebateAmount, rebate)
                .set(Order::getEffectiveAmount, effective));
        if (!marked) {
            return;
        }
        creditRebate(order, rebate);
        log.info("首单返还 userId={}, orderId={}, rebate={}", order.getUserId(), order.getId(), rebate);
    }

    @Override
    public void clawbackOnRefund(Order order, BigDecimal refundAmount) {
        if (clawbackDue(order, refundAmount).signum() <= 0) {
            return;
        }
        String lockKey = "wallet:" + order.getUserId();
        Boolean locked = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(10));
        if (Boolean.FALSE.equals(locked)) {
            throw new BusinessException("钱包处理中，请稍后重试");
        }
        try {
            clawbackOnRefundHoldingLock(order, refundAmount);
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    @Override
    public void clawbackOnRefundHoldingLock(Order order, BigDecimal refundAmount) {
        BigDecimal due = clawbackDue(order, refundAmount);
        if (due.signum() <= 0) {
            return;
        }
        Wallet wallet = walletService.getByUserId(order.getUserId());
        BigDecimal balance = wallet == null || wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal frozen = wallet == null || wallet.getFrozenAmount() == null ? BigDecimal.ZERO : wallet.getFrozenAmount();
        BigDecimal available = balance.subtract(frozen);
        // 返还已被花掉或冻结时，拒绝整笔退款，避免原路退款后差额无法追回
        if (available.compareTo(due) < 0) {
            throw new BusinessException("首单返还 ¥" + due.toPlainString() + " 需从余额扣回，当前可用余额不足，暂不能退款");
        }
        if (!walletService.deductAvailable(order.getUserId(), due)) {
            throw new BusinessException("首单返还 ¥" + due.toPlainString() + " 需从余额扣回，当前可用余额不足，暂不能退款");
        }
        wallet = walletService.getByUserId(order.getUserId());
        BigDecimal after = wallet == null || wallet.getBalance() == null ? balance.subtract(due) : wallet.getBalance();
        transactionService.record("FIRST_ORDER_REBATE_CLAWBACK", "USER", order.getUserId(), due.negate(),
                balance, after, order.getId(), null, null, "首单返还扣回，订单号 " + order.getOrderNo());
        BigDecimal clawed = order.getFirstOrderRebateClawedAmount() == null
                ? BigDecimal.ZERO : order.getFirstOrderRebateClawedAmount();
        Order patch = new Order();
        patch.setId(order.getId());
        patch.setFirstOrderRebateClawedAmount(clawed.add(due));
        orderService.updateById(patch);
        order.setFirstOrderRebateClawedAmount(clawed.add(due));
    }

    /** 本次应扣回金额；不需要扣回时返回 0 */
    private BigDecimal clawbackDue(Order order, BigDecimal refundAmount) {
        if (order == null || !Integer.valueOf(1).equals(order.getIsFirstOrder())) {
            return BigDecimal.ZERO;
        }
        BigDecimal rebate = order.getFirstOrderRebateAmount() == null ? BigDecimal.ZERO : order.getFirstOrderRebateAmount();
        if (rebate.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return FirstOrderRebateRules.clawbackDue(
                order.getAmount(), rebate, order.getFirstOrderRebateClawedAmount(), refundAmount);
    }

    /** 没有其他首单标记，且没有其他已支付的、可参与首单折扣的订单 */
    private boolean eligible(Order order) {
        long marked = orderService.count(new LambdaQueryWrapper<Order>()
                .eq(Order::getUserId, order.getUserId())
                .eq(Order::getIsFirstOrder, 1)
                .ne(Order::getId, order.getId()));
        if (marked > 0) {
            return false;
        }
        List<Payment> paid = paymentMapper.selectList(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getUserId, order.getUserId())
                .eq(Payment::getBizType, "ORDER")
                .isNotNull(Payment::getPaidAt)
                .ne(Payment::getOrderId, order.getId())
                .isNotNull(Payment::getOrderId));
        for (Payment payment : paid) {
            Order other = orderService.getById(payment.getOrderId());
            if (other == null) {
                continue;
            }
            Product product = other.getProductId() == null ? null : productService.getById(other.getProductId());
            if (!isRebateExcluded(product)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 黑名单分类（含其子分类）不享受首单折扣，也不占用首单资格。
     */
    private boolean isRebateExcluded(Product product) {
        if (product == null || product.getCategoryId() == null) {
            return false;
        }
        return excludedCategoryIds().contains(product.getCategoryId());
    }

    /** 配置中的分类 ID，并展开其全部子孙分类 */
    private Set<Long> excludedCategoryIds() {
        Set<Long> ids = new HashSet<>(FirstOrderRebateRules.parseCategoryIds(
                sysConfigService.getConfigValue("order.first_order_rebate_exclude_category_ids", "")));
        if (ids.isEmpty()) {
            return ids;
        }
        List<Category> all = categoryService.list();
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

    private void creditRebate(Order order, BigDecimal rebate) {
        Wallet wallet = walletService.getByUserId(order.getUserId());
        if (wallet == null) {
            walletService.initWallet(order.getUserId());
        }
        if (!walletService.credit(order.getUserId(), rebate)) {
            throw new BusinessException("钱包不存在");
        }
        wallet = walletService.getByUserId(order.getUserId());
        BigDecimal after = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal before = after.subtract(rebate);
        transactionService.record("FIRST_ORDER_REBATE", "USER", order.getUserId(), rebate,
                before, after, order.getId(), null, null, "首单返还，订单号 " + order.getOrderNo());
    }
}
