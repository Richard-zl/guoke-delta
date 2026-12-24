package com.delta.pay.listener;

import com.delta.common.event.BusinessEvent;
import com.delta.pay.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 用户取消待支付订单后，马上解开组合支付冻住的余额。
 * 超时自动取消不发这个事件，仍由定时任务兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ComboPaymentCancelListener {

    private final PaymentService paymentService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderCancelled(BusinessEvent event) {
        if (!"ORDER_CANCELLED".equals(event.getEventType()) || event.getOrderId() == null) {
            return;
        }
        try {
            paymentService.releaseComboPayment(event.getOrderId(), "订单已取消，释放组合支付");
        } catch (Exception e) {
            log.error("取消订单后释放组合支付失败 orderId={}", event.getOrderId(), e);
        }
    }
}
