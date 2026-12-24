package com.delta.pay.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.delta.common.enums.OrderStatusEnum;
import com.delta.common.event.BusinessEvent;
import com.delta.common.exception.BusinessException;
import com.delta.common.service.CouponService;
import com.delta.common.utils.IdGenerator;
import com.delta.order.entity.Order;
import com.delta.order.service.OrderService;
import com.delta.pay.config.WxPayConfiguration;
import com.delta.pay.entity.Payment;
import com.delta.pay.mapper.PaymentMapper;
import com.delta.pay.service.ComboPayRules;
import com.delta.pay.service.FirstOrderRebateService;
import com.delta.pay.service.PaymentService;
import com.delta.pay.service.RechargeGiftRuleService;
import com.delta.pay.service.TransactionService;
import com.delta.order.service.OrderProgressService;
import com.delta.product.entity.Product;
import com.delta.product.service.ProductService;
import com.delta.product.service.TrialOrderService;
import com.delta.system.service.SysConfigService;
import com.delta.user.entity.Wallet;
import com.delta.user.service.PointsService;
import com.delta.user.service.WalletService;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest;
import com.wechat.pay.java.service.payments.model.Transaction;
import com.wechat.pay.java.service.refund.RefundService;
import com.wechat.pay.java.service.refund.model.AmountReq;
import com.wechat.pay.java.service.refund.model.CreateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl extends ServiceImpl<PaymentMapper, Payment> implements PaymentService {
    /** 用户自助充值，支付成功后入余额并按储值规则赠积分 */
    public static final String BIZ_WALLET_RECHARGE = "WALLET_RECHARGE";
    /** 订单已关闭后才付到的微信款，原路退回时写入支付单，积分统计会排除这类记录 */
    private static final String AUTO_REFUND_REASON = "订单已关闭，自动退款";
    private static final BigDecimal RECHARGE_MIN = new BigDecimal("1.00");
    private static final BigDecimal RECHARGE_MAX = new BigDecimal("50000.00");
    private final TransactionService transactionService;
    private final OrderService orderService;
    private final OrderProgressService orderProgressService;
    private final WalletService walletService;
    private final ProductService productService;
    private final SysConfigService sysConfigService;
    private final ObjectProvider<NotificationParser> notificationParserProvider;
    private final ObjectProvider<RefundService> refundServiceProvider;
    private final ObjectProvider<JsapiServiceExtension> jsapiServiceExtensionProvider;
    private final ObjectProvider<WxPayConfiguration> wxPayConfigurationProvider;
    private final StringRedisTemplate redisTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final CouponService couponService;
    private final TrialOrderService trialOrderService;
    private final PointsService pointsService;
    private final RechargeGiftRuleService rechargeGiftRuleService;
    private final FirstOrderRebateService firstOrderRebateService;
    private final TransactionTemplate transactionTemplate;

    @Override
    public Payment createWxPayment(Long orderId, Long userId) {
        requirePayableOrder(orderId, userId);
        // 先拿钱包锁再开事务，避免和余额支付互相等待
        return withWalletLock(userId, () -> transactionTemplate.execute(status -> createWxPaymentLocked(orderId, userId)));
    }

    /** 纯微信不占用余额。若之前开过抵扣，先把冻结解开。只复用没有余额部分的微信单。 */
    private Payment createWxPaymentLocked(Long orderId, Long userId) {
        Order order = requirePayableOrder(orderId, userId);
        releaseComboPaymentHoldingLock(orderId, "改用微信支付");

        Payment existingPayment = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, orderId)
                .eq(Payment::getPayMethod, "WECHAT")
                .eq(Payment::getStatus, "PAYING")
                .last("LIMIT 1"));
        if (existingPayment != null && !hasPayingBalancePart(existingPayment.getId())) {
            return existingPayment;
        }
        return saveWechatPayment(order, userId, order.getAmount());
    }

    @Override
    public Payment prepareComboPayment(Long orderId, Long userId) {
        Order order = requirePayableOrder(orderId, userId);
        return withWalletLock(userId, () -> transactionTemplate.execute(status -> prepareComboLocked(order, userId)));
    }

    @Override
    public void releaseComboPayment(Long orderId, String reason) {
        Long userId = resolveComboUserId(orderId);
        if (userId == null) {
            transactionTemplate.executeWithoutResult(status -> releaseComboPaymentHoldingLock(orderId, reason));
            return;
        }
        withWalletLock(userId, () -> {
            transactionTemplate.executeWithoutResult(status -> releaseComboPaymentHoldingLock(orderId, reason));
            return null;
        });
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Payment createPlayerDepositPayment(Long userId) {
        BigDecimal amount = getPlayerDepositAmount();
        Payment existing = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getUserId, userId)
                .eq(Payment::getBizType, "PLAYER_DEPOSIT")
                .eq(Payment::getStatus, "PAID")
                .last("LIMIT 1"));
        if (existing != null) {
            throw new BusinessException("您已支付过押金，无需重复支付");
        }
        Payment paying = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getUserId, userId)
                .eq(Payment::getBizType, "PLAYER_DEPOSIT")
                .eq(Payment::getStatus, "PAYING")
                .last("LIMIT 1"));
        if (paying != null && amount.compareTo(paying.getAmount()) == 0) {
            return paying;
        }
        Payment payment = new Payment();
        payment.setPaymentNo(IdGenerator.nextPaymentNo());
        payment.setOrderId(null);
        payment.setUserId(userId);
        payment.setBizType("PLAYER_DEPOSIT");
        payment.setAmount(amount);
        payment.setPayMethod("WECHAT");
        payment.setStatus("PAYING");
        save(payment);
        return payment;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Payment createWalletRechargePayment(Long userId, BigDecimal amount) {
        BigDecimal normalized = normalizeRechargeAmount(amount);
        Payment payment = new Payment();
        payment.setPaymentNo(IdGenerator.nextPaymentNo());
        payment.setOrderId(null);
        payment.setUserId(userId);
        payment.setBizType(BIZ_WALLET_RECHARGE);
        payment.setAmount(normalized);
        // 创建时快照赠送金额，之后规则变更不影响该充值单
        payment.setGiftAmount(rechargeGiftRuleService.resolveGift(normalized));
        payment.setPayMethod("WECHAT");
        payment.setStatus("PAYING");
        save(payment);
        return payment;
    }

    @Override
    public Payment requirePayingRecharge(Long paymentId, Long userId) {
        Payment payment = getById(paymentId);
        if (payment == null || !BIZ_WALLET_RECHARGE.equals(payment.getBizType())) {
            throw new BusinessException("充值单不存在");
        }
        if (!userId.equals(payment.getUserId())) {
            throw new BusinessException("无权操作");
        }
        if ("PAID".equals(payment.getStatus())) {
            throw new BusinessException(4010, "该充值已支付，请勿重复支付");
        }
        if (!"PAYING".equals(payment.getStatus())) {
            throw new BusinessException("充值状态已变更，请返回小程序重新发起");
        }
        return payment;
    }

    /** 充值金额：1～50000 元，最多两位小数。服务端为准，不信任前端。 */
    private BigDecimal normalizeRechargeAmount(BigDecimal amount) {
        if (amount == null) {
            throw new BusinessException("请输入充值金额");
        }
        if (amount.scale() > 2) {
            throw new BusinessException("充值金额最多保留两位小数");
        }
        BigDecimal normalized = amount.setScale(2, RoundingMode.UNNECESSARY);
        if (normalized.compareTo(RECHARGE_MIN) < 0) {
            throw new BusinessException("充值金额不能低于1元");
        }
        if (normalized.compareTo(RECHARGE_MAX) > 0) {
            throw new BusinessException("单笔充值不能超过50000元");
        }
        return normalized;
    }

    @Override
    public boolean verifyPlayerDepositPayment(String paymentNo, Long userId) {
        if (paymentNo == null || paymentNo.isBlank()) return false;
        BigDecimal expectedAmount = getPlayerDepositAmount();
        Payment payment = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getPaymentNo, paymentNo));
        if (payment == null) return false;
        if (!"PLAYER_DEPOSIT".equals(payment.getBizType())) return false;
        if (!"PAID".equals(payment.getStatus())) return false;
        if (!userId.equals(payment.getUserId())) return false;
        if (payment.getAmount().compareTo(expectedAmount) != 0) return false;
        return true;
    }

    @Override
    public Payment createBalancePayment(Long orderId, Long userId) {
        requirePayableOrder(orderId, userId);

        String lockKey = "wallet:" + userId;
        Boolean locked = redisTemplate.opsForValue().setIfAbsent(lockKey, "1",
                java.time.Duration.ofSeconds(10));
        if (Boolean.FALSE.equals(locked)) throw new BusinessException("操作太频繁，请稍后重试");
        try {
            // 同类自调用会使 doBalancePay 上的事务注解失效，改由 TransactionTemplate 包住扣款与入账
            return transactionTemplate.execute(status -> {
                Order latest = requirePayableOrder(orderId, userId);
                releaseComboPaymentHoldingLock(orderId, "改用余额支付");
                // 纯余额支付后，旧的微信预下单不能再付，否则会和余额支付叠成两笔
                closePayingWechat(orderId);
                return doBalancePay(orderId, userId, latest);
            });
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    public Payment doBalancePay(Long orderId, Long userId, Order order) {
        if (!walletService.deductAvailable(userId, order.getAmount())) {
            throw new BusinessException("余额不足");
        }
        Wallet wallet = walletService.getByUserId(userId);
        BigDecimal balanceAfter = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal balanceBefore = balanceAfter.add(order.getAmount());

        Payment payment = new Payment();
        payment.setPaymentNo(IdGenerator.nextPaymentNo());
        payment.setOrderId(orderId);
        payment.setUserId(userId);
        payment.setBizType("ORDER");
        payment.setAmount(order.getAmount());
        payment.setPayMethod("BALANCE");
        payment.setStatus("PAID");
        payment.setPaidAt(LocalDateTime.now());
        save(payment);

        transactionService.record("CONSUMPTION", "USER", userId, order.getAmount().negate(),
                balanceBefore, balanceAfter, orderId, payment.getId(), null, "余额支付");

        completeOrderPayment(order, "USER", userId, "余额支付成功");
        return payment;
    }

    /** 订单置为已支付，并在持有钱包锁的前提下处理首单返还 */
    private void completeOrderPayment(Order order, String operatorType, Long operatorId, String progressContent) {
        String fromStatus = order.getStatus();
        order.setStatus(OrderStatusEnum.PAID.name());
        order.setUpdatedAt(LocalDateTime.now());
        orderService.updateById(order);
        recordProgress(order.getId(), fromStatus, OrderStatusEnum.PAID.name(), operatorType, operatorId, progressContent);
        incrementSalesCount(order.getProductId());
        couponService.markCouponUsed(order.getUserCouponId(), order.getId());
        redisTemplate.delete("order:pay_timeout:" + order.getId());
        eventPublisher.publishEvent(new BusinessEvent(this, "ORDER_PAID",
                "USER", order.getUserId(), order.getId(), "订单支付成功，等待打手接单"));
        if (order.getDesignatedPlayerId() != null) {
            try {
                orderService.assignOrder(order.getId(), order.getDesignatedPlayerId());
            } catch (Exception e) {
                log.warn("支付成功后自动指派失败 orderId={} playerId={}", order.getId(), order.getDesignatedPlayerId(), e);
            }
        }
        firstOrderRebateService.applyIfEligible(order);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleWxPayV3Notify(String jsonData, String serial, String nonce, String timestamp, String signature) {
        log.info("处理微信支付V3回调");
        NotificationParser notificationParser = notificationParserProvider.getIfAvailable();
        if (notificationParser == null) {
            throw new BusinessException("微信支付未启用，无法处理支付回调");
        }
        try {
            RequestParam requestParam = new RequestParam.Builder()
                    .serialNumber(serial)
                    .nonce(nonce)
                    .signature(signature)
                    .timestamp(timestamp)
                    .body(jsonData)
                    .build();

            Transaction transaction = notificationParser.parse(requestParam, Transaction.class);

            String outTradeNo = transaction.getOutTradeNo();
            String transactionId = transaction.getTransactionId();
            Transaction.TradeStateEnum tradeState = transaction.getTradeState();

            log.info("V3回调解密: outTradeNo={}, transactionId={}, tradeState={}", outTradeNo, transactionId, tradeState);

            if (tradeState != Transaction.TradeStateEnum.SUCCESS) {
                log.warn("支付未成功, tradeState={}", tradeState);
                return;
            }

            Payment payment = getOne(new LambdaQueryWrapper<Payment>()
                    .eq(Payment::getPaymentNo, outTradeNo));
            if (payment == null || "PAID".equals(payment.getStatus()) || "REFUNDED".equals(payment.getStatus())) {
                return;
            }

            // 余额充值没有订单，入账后直接结束，避免走到订单支付逻辑
            if (BIZ_WALLET_RECHARGE.equals(payment.getBizType())) {
                creditWalletRecharge(payment, transactionId, transaction);
                return;
            }

            Order order = payment.getOrderId() != null ? orderService.getById(payment.getOrderId()) : null;
            if (order != null) {
                assertCallbackAmount(payment, transaction);
            }
            boolean pendingOrder = order != null && OrderStatusEnum.PENDING_PAYMENT.name().equals(order.getStatus());
            // 支付单已作废，或订单已经不是待支付：钱退回微信，订单保持原样
            if (order != null && ("FAILED".equals(payment.getStatus()) || !pendingOrder)) {
                autoRefundClosedPayment(payment, transactionId, order);
                return;
            }
            if (pendingOrder) {
                validateTrialOrderPayment(order, order.getUserId(), order.getId());
                withWalletLock(order.getUserId(), () -> {
                    boolean marked = update(new LambdaUpdateWrapper<Payment>()
                            .eq(Payment::getId, payment.getId())
                            .eq(Payment::getStatus, "PAYING")
                            .set(Payment::getStatus, "PAID")
                            .set(Payment::getWxTransactionId, transactionId)
                            .set(Payment::getPaidAt, LocalDateTime.now()));
                    if (!marked) {
                        log.info("支付单已处理，跳过 paymentNo={}", payment.getPaymentNo());
                        return null;
                    }
                    payment.setStatus("PAID");
                    deductComboBalance(payment, order);
                    completeOrderPayment(order, "SYSTEM", null, "微信支付成功");
                    return null;
                });
                return;
            }
            // 打手押金等没有订单的支付，只把支付单标成已支付
            payment.setStatus("PAID");
            payment.setWxTransactionId(transactionId);
            payment.setPaidAt(LocalDateTime.now());
            updateById(payment);
        } catch (Exception e) {
            log.error("处理微信支付V3回调失败", e);
            throw new BusinessException("回调处理失败");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refund(Long paymentId, BigDecimal refundAmount, String reason) {
        Payment payment = getById(paymentId);
        if (payment == null) throw new BusinessException("支付记录不存在");
        if (!"PAID".equals(payment.getStatus())) throw new BusinessException("该支付记录不可退款");
        // 订单退款按整单拆分微信和余额；没有订单的记录（押金）仍退这一条
        if (payment.getOrderId() != null) {
            refundByOrderId(payment.getOrderId(), refundAmount, reason);
            return;
        }
        if (refundAmount.compareTo(payment.getAmount()) > 0) throw new BusinessException("退款金额不可超过支付金额");
        processRefund(payment, refundAmount, reason);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refundByOrderId(Long orderId, String reason) {
        List<Payment> paid = listPaidOrderPayments(orderId);
        if (paid.isEmpty()) {
            log.warn("退款跳过: 未找到已支付记录, orderId={}", orderId);
            return;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (Payment payment : paid) {
            if (payment.getAmount() != null) {
                total = total.add(payment.getAmount());
            }
        }
        refundByOrderId(orderId, total, reason);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void refundByOrderId(Long orderId, BigDecimal refundAmount, String reason) {
        List<Payment> paid = listPaidOrderPayments(orderId);
        if (paid.isEmpty()) {
            throw new BusinessException("没有可退款的支付记录");
        }
        if (refundAmount == null || refundAmount.signum() <= 0) {
            throw new BusinessException("退款金额必须大于0");
        }
        BigDecimal wechatPaid = sumPayMethod(paid, "WECHAT");
        BigDecimal balancePaid = sumPayMethod(paid, "BALANCE");
        ComboPayRules.RefundSplit split;
        try {
            split = ComboPayRules.allocateRefund(refundAmount, wechatPaid, balancePaid);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("退款金额不可超过支付金额");
        }

        Order order = orderService.getById(orderId);
        Long userId = order != null ? order.getUserId() : paid.get(0).getUserId();
        // 先退余额、再扣回首单返还，最后才调微信。余额不够扣回时整笔回滚，微信不会退
        withWalletLock(userId, () -> {
            if (split.balanceRefund().signum() > 0) {
                refundBalancePortion(paid, split.balanceRefund(), reason);
            }
            if (order != null) {
                firstOrderRebateService.clawbackOnRefundHoldingLock(order, refundAmount);
            }
            List<Payment> wechatRefunds = markWechatRefunds(paid, split.wechatRefund(), reason);
            if (order != null) {
                String fromStatus = order.getStatus();
                order.setStatus(OrderStatusEnum.REFUNDED.name());
                order.setUpdatedAt(LocalDateTime.now());
                orderService.updateById(order);
                recordProgress(orderId, fromStatus, OrderStatusEnum.REFUNDED.name(), "SYSTEM", null, "退款完成: " + reason);
                eventPublisher.publishEvent(new BusinessEvent(this, "ORDER_REFUNDED", "USER", order.getUserId(), orderId, "订单已退款"));
                couponService.restoreCouponOnRefund(order.getUserCouponId(), orderId);
            }
            for (Payment wechat : wechatRefunds) {
                submitWechatRefund(wechat, wechat.getRefundAmount(), reason);
            }
            return null;
        });
    }

    private void processRefund(Payment payment, BigDecimal refundAmount, String reason) {
        payment.setRefundNo(IdGenerator.nextPaymentNo());
        payment.setRefundAmount(refundAmount);
        payment.setRefundReason(reason);
        payment.setRefundTime(LocalDateTime.now());

        if ("BALANCE".equals(payment.getPayMethod())) {
            if (!walletService.credit(payment.getUserId(), refundAmount)) {
                throw new BusinessException("钱包不存在");
            }
            Wallet wallet = walletService.getByUserId(payment.getUserId());
            BigDecimal balanceAfter = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
            BigDecimal balanceBefore = balanceAfter.subtract(refundAmount);
            transactionService.record("REFUND", "USER", payment.getUserId(), refundAmount,
                    balanceBefore, balanceAfter, payment.getOrderId(), payment.getId(), null, "退款: " + reason);
            log.info("余额退款完成: orderId={}, amount={}", payment.getOrderId(), refundAmount);
        } else if ("WECHAT".equals(payment.getPayMethod())) {
            submitWechatRefund(payment, refundAmount, reason);
        }

        payment.setStatus("REFUNDED");
        updateById(payment);
    }

    /**
     * 服务号支付成功后把充值金额计入用户余额，并按储值规则赠积分。
     * 用状态条件更新保证微信重复回调只入账一次。
     */
    private void creditWalletRecharge(Payment payment, String transactionId, Transaction wxTransaction) {
        Integer paidFen = wxTransaction.getAmount() == null ? null : wxTransaction.getAmount().getTotal();
        int expectFen = payment.getAmount().movePointRight(2).intValueExact();
        if (paidFen == null || paidFen != expectFen) {
            log.error("充值回调金额不一致 paymentNo={}, expectFen={}, paidFen={}", payment.getPaymentNo(), expectFen, paidFen);
            throw new BusinessException("充值金额不一致");
        }

        String lockKey = "wallet:" + payment.getUserId();
        Boolean locked = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(10));
        if (Boolean.FALSE.equals(locked)) {
            throw new BusinessException("钱包处理中，请稍后重试");
        }
        try {
            boolean marked = update(new LambdaUpdateWrapper<Payment>()
                    .eq(Payment::getId, payment.getId())
                    .eq(Payment::getStatus, "PAYING")
                    .set(Payment::getStatus, "PAID")
                    .set(Payment::getWxTransactionId, transactionId)
                    .set(Payment::getPaidAt, LocalDateTime.now()));
            if (!marked) {
                log.info("充值单已处理，跳过 paymentNo={}", payment.getPaymentNo());
                return;
            }

            Wallet wallet = walletService.getByUserId(payment.getUserId());
            if (wallet == null) {
                walletService.initWallet(payment.getUserId());
            }
            BigDecimal principal = payment.getAmount();
            BigDecimal gift = payment.getGiftAmount() == null ? BigDecimal.ZERO : payment.getGiftAmount();
            if (!walletService.credit(payment.getUserId(), principal)) {
                throw new BusinessException("钱包不存在");
            }
            wallet = walletService.getByUserId(payment.getUserId());
            BigDecimal afterPrincipal = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
            BigDecimal before = afterPrincipal.subtract(principal);
            transactionService.record("RECHARGE", "USER", payment.getUserId(), principal,
                    before, afterPrincipal, null, payment.getId(), null, "账户充值");

            BigDecimal after = afterPrincipal;
            if (gift.signum() > 0) {
                walletService.credit(payment.getUserId(), gift);
                wallet = walletService.getByUserId(payment.getUserId());
                after = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
                transactionService.record("RECHARGE_GIFT", "USER", payment.getUserId(), gift,
                        after.subtract(gift), after, null, payment.getId(), null, "充值赠送");
            }

            // 积分只按本金计算，赠送金额不加积分
            pointsService.addPointsByRecharge(payment.getUserId(), principal);
            log.info("账户充值到账 userId={}, amount={}, paymentNo={}",
                    payment.getUserId(), payment.getAmount(), payment.getPaymentNo());
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    private void validateTrialOrderPayment(Order order, Long userId, Long orderId) {
        if (order == null || order.getProductId() == null) {
            return;
        }
        Product product = productService.getById(order.getProductId());
        if (product != null) {
            trialOrderService.validateTrialOrderForPay(userId, orderId, product);
        }
    }

    private void incrementSalesCount(Long productId) {
        if (productId == null) return;
        Product product = productService.getById(productId);
        if (product != null) {
            product.setSalesCount((product.getSalesCount() == null ? 0 : product.getSalesCount()) + 1);
            productService.updateById(product);
        }
    }

    private void recordProgress(Long orderId, String from, String to, String operatorType, Long operatorId, String content) {
        com.delta.order.entity.OrderProgress progress = new com.delta.order.entity.OrderProgress();
        progress.setOrderId(orderId);
        progress.setType("STATUS_CHANGE");
        progress.setFromStatus(from);
        progress.setToStatus(to);
        progress.setOperatorType(operatorType);
        progress.setOperatorId(operatorId);
        progress.setContent(content);
        progress.setCreatedAt(LocalDateTime.now());
        orderProgressService.save(progress);
    }

    /** 待支付订单的公共校验，纯微信、余额、组合支付共用 */
    private Order requirePayableOrder(Long orderId, Long userId) {
        Order order = orderService.getById(orderId);
        if (order == null) throw new BusinessException("订单不存在");
        if (!OrderStatusEnum.PENDING_PAYMENT.name().equals(order.getStatus()))
            throw new BusinessException("订单状态不允许支付");
        if (!order.getUserId().equals(userId)) throw new BusinessException("无权操作");
        if (order.getPayDeadline() != null && order.getPayDeadline().isBefore(LocalDateTime.now()))
            throw new BusinessException("订单已超时，请重新下单");
        validateTrialOrderPayment(order, userId, orderId);
        Payment paidPayment = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, orderId)
                .eq(Payment::getStatus, "PAID")
                .last("LIMIT 1"));
        if (paidPayment != null) {
            throw new BusinessException(4010, "该订单已支付，请勿重复支付");
        }
        return order;
    }

    /** 持有钱包锁时创建组合支付。余额不够抵扣则只建一张普通微信单。 */
    private Payment prepareComboLocked(Order order, Long userId) {
        order = requirePayableOrder(order.getId(), userId);
        releaseComboPaymentHoldingLock(order.getId(), "重新发起组合支付");
        // 之前的纯微信预下单也要关掉，避免用户付了整单又冻着余额
        closePayingWechat(order.getId());
        Wallet wallet = walletService.getByUserId(userId);
        BigDecimal balance = wallet == null || wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal frozen = wallet == null || wallet.getFrozenAmount() == null ? BigDecimal.ZERO : wallet.getFrozenAmount();
        ComboPayRules.Split split = ComboPayRules.deduct(order.getAmount(), balance.subtract(frozen));
        if (split.balanceDeduct().signum() <= 0) {
            return saveWechatPayment(order, userId, order.getAmount());
        }
        if (!walletService.freeze(userId, split.balanceDeduct())) {
            throw new BusinessException("余额已变动，请重试");
        }
        Wallet latest = walletService.getByUserId(userId);
        BigDecimal after = latest == null || latest.getBalance() == null ? balance : latest.getBalance();
        Payment wechat = saveWechatPayment(order, userId, split.wechatPay());
        Payment balancePay = new Payment();
        balancePay.setPaymentNo(IdGenerator.nextPaymentNo());
        balancePay.setOrderId(order.getId());
        balancePay.setUserId(userId);
        balancePay.setBizType("ORDER");
        balancePay.setAmount(split.balanceDeduct());
        balancePay.setPayMethod("BALANCE");
        balancePay.setStatus("PAYING");
        balancePay.setRelatedPaymentId(wechat.getId());
        save(balancePay);
        // 冻结不改变余额，流水金额用负数表示被锁住的部分，前后余额相同
        transactionService.record("BALANCE_FREEZE", "USER", userId, split.balanceDeduct().negate(),
                after, after, order.getId(), balancePay.getId(), null,
                "组合支付冻结，订单号 " + order.getOrderNo());
        return wechat;
    }

    /** 解开该订单仍在支付中的余额冻结，并关掉对应的微信预下单。调用方需已持有钱包锁。 */
    private void releaseComboPaymentHoldingLock(Long orderId, String reason) {
        List<Payment> balances = list(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, orderId)
                .eq(Payment::getPayMethod, "BALANCE")
                .eq(Payment::getStatus, "PAYING"));
        for (Payment balance : balances) {
            BigDecimal amount = balance.getAmount() == null ? BigDecimal.ZERO : balance.getAmount();
            if (amount.signum() > 0 && !walletService.unfreeze(balance.getUserId(), amount)) {
                throw new BusinessException("余额已变动，请重试");
            }
            if (amount.signum() > 0) {
                Wallet wallet = walletService.getByUserId(balance.getUserId());
                BigDecimal current = wallet == null || wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
                transactionService.record("BALANCE_UNFREEZE", "USER", balance.getUserId(), amount,
                        current, current, orderId, balance.getId(), null, "组合支付解冻，" + reason);
            }
            balance.setStatus("FAILED");
            updateById(balance);
            if (balance.getRelatedPaymentId() == null) {
                continue;
            }
            Payment wechat = getById(balance.getRelatedPaymentId());
            if (wechat != null && "WECHAT".equals(wechat.getPayMethod()) && "PAYING".equals(wechat.getStatus())) {
                closeWechatOrder(wechat);
                wechat.setStatus("FAILED");
                updateById(wechat);
            }
        }
    }

    private Payment saveWechatPayment(Order order, Long userId, BigDecimal amount) {
        Payment payment = new Payment();
        payment.setPaymentNo(IdGenerator.nextPaymentNo());
        payment.setOrderId(order.getId());
        payment.setUserId(userId);
        payment.setBizType("ORDER");
        payment.setAmount(amount);
        payment.setPayMethod("WECHAT");
        payment.setStatus("PAYING");
        save(payment);
        return payment;
    }

    private boolean hasPayingBalancePart(Long wechatPaymentId) {
        return count(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getRelatedPaymentId, wechatPaymentId)
                .eq(Payment::getPayMethod, "BALANCE")
                .eq(Payment::getStatus, "PAYING")) > 0;
    }

    private Long resolveComboUserId(Long orderId) {
        Order order = orderService.getById(orderId);
        if (order != null && order.getUserId() != null) {
            return order.getUserId();
        }
        Payment paying = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, orderId)
                .eq(Payment::getPayMethod, "BALANCE")
                .eq(Payment::getStatus, "PAYING")
                .last("LIMIT 1"));
        return paying == null ? null : paying.getUserId();
    }

    /** 微信回调金额（分）必须等于这张微信单自己的金额 */
    private void assertCallbackAmount(Payment payment, Transaction wxTransaction) {
        Integer paidFen = wxTransaction.getAmount() == null ? null : wxTransaction.getAmount().getTotal();
        int expectFen = payment.getAmount().movePointRight(2).intValueExact();
        if (paidFen == null || paidFen != expectFen) {
            log.error("订单回调金额不一致 paymentNo={}, expectFen={}, paidFen={}", payment.getPaymentNo(), expectFen, paidFen);
            throw new BusinessException("支付金额不一致");
        }
    }

    /** 微信已付但订单不能再收款：原路退回，并放开还冻着的余额。不改订单状态。 */
    private void autoRefundClosedPayment(Payment payment, String transactionId, Order order) {
        log.error("订单已关闭或支付单已失效，自动退回微信款 paymentNo={}, orderId={}, paymentStatus={}, orderStatus={}",
                payment.getPaymentNo(), payment.getOrderId(), payment.getStatus(), order.getStatus());
        withWalletLock(payment.getUserId(), () -> {
            payment.setRefundNo(IdGenerator.nextPaymentNo());
            payment.setRefundAmount(payment.getAmount());
            payment.setRefundReason(AUTO_REFUND_REASON);
            payment.setRefundTime(LocalDateTime.now());
            payment.setWxTransactionId(transactionId);
            payment.setPaidAt(LocalDateTime.now());
            submitWechatRefund(payment, payment.getAmount(), AUTO_REFUND_REASON);
            payment.setStatus("REFUNDED");
            updateById(payment);
            releasePayingBalanceOf(payment, "订单已关闭，释放冻结");
            return null;
        });
    }

    /** 组合支付回调：扣掉先前冻结的余额，并记消费流水。没有余额部分时直接返回。 */
    private void deductComboBalance(Payment wechatPayment, Order order) {
        Payment balance = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getRelatedPaymentId, wechatPayment.getId())
                .eq(Payment::getPayMethod, "BALANCE")
                .eq(Payment::getStatus, "PAYING")
                .last("LIMIT 1"));
        if (balance == null) {
            return;
        }
        if (!walletService.deductFrozen(order.getUserId(), balance.getAmount())) {
            throw new BusinessException("余额已变动，请重试");
        }
        Wallet wallet = walletService.getByUserId(order.getUserId());
        BigDecimal after = wallet == null || wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal before = after.add(balance.getAmount());
        balance.setStatus("PAID");
        balance.setPaidAt(LocalDateTime.now());
        updateById(balance);
        transactionService.record("CONSUMPTION", "USER", order.getUserId(), balance.getAmount().negate(),
                before, after, order.getId(), balance.getId(), null, "组合支付-余额部分");
    }

    /** 自动退款时，如果余额部分还停在冻结中，就解冻并作废 */
    private void releasePayingBalanceOf(Payment wechatPayment, String reason) {
        Payment balance = getOne(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getRelatedPaymentId, wechatPayment.getId())
                .eq(Payment::getPayMethod, "BALANCE")
                .eq(Payment::getStatus, "PAYING")
                .last("LIMIT 1"));
        if (balance == null || balance.getAmount() == null || balance.getAmount().signum() <= 0) {
            return;
        }
        if (!walletService.unfreeze(balance.getUserId(), balance.getAmount())) {
            throw new BusinessException("余额已变动，请重试");
        }
        Wallet wallet = walletService.getByUserId(balance.getUserId());
        BigDecimal current = wallet == null || wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        transactionService.record("BALANCE_UNFREEZE", "USER", balance.getUserId(), balance.getAmount(),
                current, current, balance.getOrderId(), balance.getId(), null, reason);
        balance.setStatus("FAILED");
        updateById(balance);
    }

    private List<Payment> listPaidOrderPayments(Long orderId) {
        return list(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, orderId)
                .eq(Payment::getStatus, "PAID")
                .orderByAsc(Payment::getId));
    }

    private BigDecimal sumPayMethod(List<Payment> payments, String payMethod) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Payment payment : payments) {
            if (payMethod.equals(payment.getPayMethod()) && payment.getAmount() != null) {
                sum = sum.add(payment.getAmount());
            }
        }
        return sum;
    }

    /** 余额部分先入账并记退款流水。微信退款放在调用方的最后一步。 */
    private void refundBalancePortion(List<Payment> paid, BigDecimal balanceRefund, String reason) {
        BigDecimal left = balanceRefund;
        for (Payment payment : paid) {
            if (!"BALANCE".equals(payment.getPayMethod()) || left.signum() <= 0) {
                continue;
            }
            BigDecimal part = left.min(payment.getAmount());
            if (!walletService.credit(payment.getUserId(), part)) {
                throw new BusinessException("钱包不存在");
            }
            Wallet wallet = walletService.getByUserId(payment.getUserId());
            BigDecimal after = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
            BigDecimal before = after.subtract(part);
            markRefunded(payment, part, reason);
            transactionService.record("REFUND", "USER", payment.getUserId(), part,
                    before, after, payment.getOrderId(), payment.getId(), null, "退款: " + reason);
            log.info("余额退款完成: orderId={}, amount={}", payment.getOrderId(), part);
            left = left.subtract(part);
        }
    }

    /** 先把微信退款单号写入支付单，真正请求微信由调用方在事务末尾发起 */
    private List<Payment> markWechatRefunds(List<Payment> paid, BigDecimal wechatRefund, String reason) {
        List<Payment> marked = new ArrayList<>();
        BigDecimal left = wechatRefund;
        for (Payment payment : paid) {
            if (!"WECHAT".equals(payment.getPayMethod()) || left.signum() <= 0) {
                continue;
            }
            BigDecimal part = left.min(payment.getAmount());
            markRefunded(payment, part, reason);
            marked.add(payment);
            left = left.subtract(part);
        }
        return marked;
    }

    private void markRefunded(Payment payment, BigDecimal refundAmount, String reason) {
        payment.setRefundNo(IdGenerator.nextPaymentNo());
        payment.setRefundAmount(refundAmount);
        payment.setRefundReason(reason);
        payment.setRefundTime(LocalDateTime.now());
        payment.setStatus("REFUNDED");
        updateById(payment);
    }

    /** 向微信发起退款。total 用这张支付单自己的金额，不能用整单金额。 */
    private void submitWechatRefund(Payment payment, BigDecimal refundAmount, String reason) {
        RefundService refundService = refundServiceProvider.getIfAvailable();
        if (refundService == null) {
            throw new BusinessException("微信支付未启用，无法发起微信退款");
        }
        if (payment.getRefundNo() == null || payment.getRefundNo().isBlank()) {
            payment.setRefundNo(IdGenerator.nextPaymentNo());
        }
        try {
            CreateRequest refundRequest = new CreateRequest();
            refundRequest.setOutTradeNo(payment.getPaymentNo());
            refundRequest.setOutRefundNo(payment.getRefundNo());
            refundRequest.setReason(reason);
            AmountReq amountReq = new AmountReq();
            amountReq.setRefund(refundAmount.multiply(new BigDecimal("100")).longValue());
            amountReq.setTotal(payment.getAmount().multiply(new BigDecimal("100")).longValue());
            amountReq.setCurrency("CNY");
            refundRequest.setAmount(amountReq);
            refundService.create(refundRequest);
            log.info("微信退款请求已提交: orderId={}, refundNo={}", payment.getOrderId(), payment.getRefundNo());
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("微信退款请求失败: orderId={}", payment.getOrderId(), e);
            throw new BusinessException("微信退款请求失败");
        }
    }

    /** 把该订单仍在支付中的微信单关掉。组合支付或余额支付开始前调用，避免旧单还能付款。 */
    private void closePayingWechat(Long orderId) {
        List<Payment> wechats = list(new LambdaQueryWrapper<Payment>()
                .eq(Payment::getOrderId, orderId)
                .eq(Payment::getPayMethod, "WECHAT")
                .eq(Payment::getStatus, "PAYING"));
        for (Payment wechat : wechats) {
            closeWechatOrder(wechat);
            wechat.setStatus("FAILED");
            updateById(wechat);
        }
    }

    /** 关单失败只记日志，支付单仍会标成失败，迟到的成功回调会自动退款 */
    private void closeWechatOrder(Payment payment) {
        JsapiServiceExtension jsapi = jsapiServiceExtensionProvider.getIfAvailable();
        WxPayConfiguration config = wxPayConfigurationProvider.getIfAvailable();
        if (jsapi == null || config == null || config.getMchId() == null || config.getMchId().isBlank()) {
            log.warn("微信关单跳过，支付未启用 paymentNo={}", payment.getPaymentNo());
            return;
        }
        try {
            CloseOrderRequest request = new CloseOrderRequest();
            request.setMchid(config.getMchId());
            request.setOutTradeNo(payment.getPaymentNo());
            jsapi.closeOrder(request);
        } catch (Exception e) {
            log.warn("微信关单失败 paymentNo={}", payment.getPaymentNo(), e);
        }
    }

    private <T> T withWalletLock(Long userId, Supplier<T> action) {
        String lockKey = "wallet:" + userId;
        Boolean locked = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(10));
        if (!Boolean.TRUE.equals(locked)) {
            throw new BusinessException("钱包处理中，请稍后重试");
        }
        try {
            return action.get();
        } finally {
            redisTemplate.delete(lockKey);
        }
    }

    private BigDecimal getPlayerDepositAmount() {
        String amountStr = sysConfigService.getConfigValue("player.deposit_amount", "100");
        try {
            return new BigDecimal(amountStr);
        } catch (Exception e) {
            log.warn("打手押金金额配置无效，使用默认值100，config={}", amountStr);
            return new BigDecimal("100");
        }
    }
}
