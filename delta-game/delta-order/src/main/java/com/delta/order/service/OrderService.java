package com.delta.order.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.delta.order.dto.CreateOrderRequest;
import com.delta.order.entity.Order;

import java.math.BigDecimal;

public interface OrderService extends IService<Order> {
    Order createOrder(Long userId, CreateOrderRequest request);
    void cancelOrder(Long orderId, Long userId);
    /** 订单列表直接退款。reason 必须是允许的退款原因。 */
    void csCancelOrder(Long orderId, Long operatorId, String reason);
    /** 审核通过后执行全额退款（仅 PAID / ASSIGNED），reason 为客服选择的退款原因 */
    void refundAfterReview(Long orderId, Long operatorId, String reason);
    void assignOrder(Long orderId, Long playerId);
    void assignOrder(Long orderId, Long playerId, Long playerId2, String operatorType, Long operatorId);
    /**
     * 后台强制改派。已接单及之后的状态先清空打手退回待接单，再按现有规则指派。
     * 原因必填，同时关闭该订单未处理的退款申请和换人申请。
     */
    void forceReassign(Long orderId, Long playerId, Long playerId2, String operatorType, Long operatorId, String reason);
    /**
     * 校验强制退款的状态和金额，关闭未处理的申请。
     * 返回被替换的打手 ID，实际退款由支付模块完成。
     */
    Long prepareForceRefund(Long orderId, BigDecimal amount, Long operatorId, String reason);
    void acceptOrder(Long orderId, Long playerId);
    void rejectAssign(Long orderId, Long playerId, String reason);
    void startOrder(Long orderId, Long playerId);
    void completeOrder(Long orderId, Long playerId, String endServiceImages);
    void confirmOrder(Long orderId, Long userId);
    void manualConfirmOrder(Long orderId, Long operatorId, String operatorType);
    void disputeOrder(Long orderId);
    void arbitrateOrder(Long orderId, String result, Long operatorId);
    void markReviewed(Long orderId);
}