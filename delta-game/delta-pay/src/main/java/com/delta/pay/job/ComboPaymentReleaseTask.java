package com.delta.pay.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.delta.common.enums.OrderStatusEnum;
import com.delta.common.redis.service.RedisService;
import com.delta.order.entity.Order;
import com.delta.order.service.OrderService;
import com.delta.pay.entity.Payment;
import com.delta.pay.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 组合支付补偿：订单取消或超时后，把还冻在余额里的金额解开。
 * 超时取消任务在 common 模块里直接改订单，够不到钱包，所以释放放在支付模块。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ComboPaymentReleaseTask {

    private final PaymentService paymentService;
    private final OrderService orderService;
    private final RedisService redisService;

    @Scheduled(cron = "0 */5 * * * ?")
    public void execute() {
        if (!redisService.tryLock("lock:task:combo_release", 4, TimeUnit.MINUTES)) {
            return;
        }
        try {
            List<Payment> paying = paymentService.list(new LambdaQueryWrapper<Payment>()
                    .eq(Payment::getPayMethod, "BALANCE")
                    .eq(Payment::getStatus, "PAYING")
                    .isNotNull(Payment::getOrderId));
            Set<Long> orderIds = new LinkedHashSet<>();
            for (Payment payment : paying) {
                orderIds.add(payment.getOrderId());
            }
            for (Long orderId : orderIds) {
                releaseIfStale(orderId);
            }
        } finally {
            redisService.unlock("lock:task:combo_release");
        }
    }

    private void releaseIfStale(Long orderId) {
        Order order = orderService.getById(orderId);
        if (order == null) {
            log.error("组合支付余额单对应订单不存在，释放冻结 orderId={}", orderId);
            paymentService.releaseComboPayment(orderId, "订单不存在，释放组合支付");
            return;
        }
        if (OrderStatusEnum.PAID.name().equals(order.getStatus())) {
            log.error("组合支付余额单仍为支付中，但订单已支付 orderId={}", orderId);
            return;
        }
        if (OrderStatusEnum.CANCELLED.name().equals(order.getStatus())) {
            paymentService.releaseComboPayment(orderId, "订单已取消，释放组合支付");
            return;
        }
        boolean pending = OrderStatusEnum.PENDING_PAYMENT.name().equals(order.getStatus());
        boolean overdue = order.getPayDeadline() != null
                && order.getPayDeadline().plusMinutes(5).isBefore(LocalDateTime.now());
        if (pending && overdue) {
            paymentService.releaseComboPayment(orderId, "订单超时未支付，释放组合支付");
            return;
        }
        if (!pending) {
            // 订单已经往下走，余额却还冻着，先记日志，避免误把已扣的钱解开
            log.error("组合支付余额单与订单状态不一致 orderId={}, status={}", orderId, order.getStatus());
        }
    }
}
