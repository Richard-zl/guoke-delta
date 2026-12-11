package com.delta.cs.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.delta.common.annotation.OpLog;
import com.delta.common.domain.PageQuery;
import com.delta.common.domain.R;
import com.delta.common.exception.BusinessException;
import com.delta.common.mapper.StatsMapper;
import com.delta.common.util.QueryDateUtils;
import com.delta.order.dto.OrderListQuery;
import com.delta.order.entity.Order;
import com.delta.order.entity.OrderProgress;
import com.delta.order.service.OrderDisplayEnricher;
import com.delta.order.service.OrderProgressService;
import com.delta.order.service.OrderQueryBuilder;
import com.delta.order.service.OrderService;
import com.delta.common.annotation.OpLog;
import com.delta.common.exception.BusinessException;
import com.delta.common.security.utils.SecurityUtils;
import com.delta.pay.service.PaymentService;
import com.delta.system.entity.Admin;
import com.delta.system.service.AdminService;
import com.delta.system.support.AdminRoleCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/cs/order")
@RequiredArgsConstructor
public class CsOrderController {
    private final OrderService orderService;
    private final OrderProgressService orderProgressService;
    private final OrderDisplayEnricher orderDisplayEnricher;
    private final StatsMapper statsMapper;
    private final PaymentService paymentService;
    private final AdminService adminService;

    @GetMapping("/list")
    public R<Page<Order>> list(PageQuery query,
                               @RequestParam(value = "status", required = false) String status,
                               @RequestParam(value = "statusIn", required = false) String statusIn,
                               @RequestParam(value = "orderNo", required = false) String orderNo,
                               @RequestParam(value = "keyword", required = false) String keyword,
                               @RequestParam(value = "userId", required = false) Long userId,
                               @RequestParam(value = "playerId", required = false) Long playerId,
                               @RequestParam(value = "productId", required = false) Long productId,
                               @RequestParam(value = "createdAtStart", required = false) String createdAtStart,
                               @RequestParam(value = "createdAtEnd", required = false) String createdAtEnd,
                               @RequestParam(value = "unassigned", required = false) Boolean unassigned) {
        OrderListQuery listQuery = new OrderListQuery();
        listQuery.setOrderNo(orderNo);
        listQuery.setKeyword(keyword);
        listQuery.setStatus(status);
        listQuery.setStatusIn(statusIn);
        listQuery.setUserId(userId);
        listQuery.setPlayerId(playerId);
        listQuery.setProductId(productId);
        listQuery.setCreatedAtStart(QueryDateUtils.parseStart(createdAtStart));
        listQuery.setCreatedAtEnd(QueryDateUtils.parseEnd(createdAtEnd));
        listQuery.setUnassigned(unassigned);

        Page<Order> page = orderService.page(
                new Page<>(query.getPageNum(), query.getPageSize()),
                OrderQueryBuilder.build(listQuery));
        orderDisplayEnricher.enrichList(page.getRecords());
        return R.ok(page);
    }

    @GetMapping("/{id}")
    public R<Order> detail(@PathVariable Long id) {
        Order order = orderService.getById(id);
        if (order != null) orderDisplayEnricher.enrich(order);
        return R.ok(order);
    }

    @GetMapping("/{id}/progress")
    public R<List<OrderProgress>> progress(@PathVariable Long id) {
        return R.ok(orderProgressService.list(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<OrderProgress>()
                .eq(OrderProgress::getOrderId, id).orderByAsc(OrderProgress::getCreatedAt)));
    }

    @PostMapping("/{id}/assign/{playerId}")
    public R<Void> assign(@PathVariable Long id, 
                          @PathVariable Long playerId,
                          @RequestParam(required = false) Long playerId2) {
        orderService.assignOrder(id, playerId, playerId2, "CS", SecurityUtils.getUserId());
        return R.ok();
    }

    @PostMapping("/{id}/refund")
    public R<Void> refund(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        String remark = body != null ? body.get("remark") : null;
        orderService.csCancelOrder(id, SecurityUtils.getUserId(), remark);
        return R.ok();
    }

    @OpLog(module = "order", operation = "强制改派")
    @PostMapping("/{id}/force-reassign/{playerId}")
    public R<Void> forceReassign(@PathVariable Long id, @PathVariable Long playerId,
                                 @RequestParam(required = false) Long playerId2,
                                 @RequestBody Map<String, String> body) {
        requireStaff();
        String reason = body == null ? null : body.get("reason");
        orderService.forceReassign(id, playerId, playerId2, "CS", SecurityUtils.getUserId(), reason);
        return R.ok();
    }

    @OpLog(module = "order", operation = "强制退款")
    @PostMapping("/{id}/force-refund")
    @Transactional(rollbackFor = Exception.class)
    public R<Void> forceRefund(@PathVariable Long id, @RequestBody Map<String, String> body) {
        requireStaff();
        String reason = body == null ? null : body.get("reason");
        BigDecimal amount = parseAmount(body == null ? null : body.get("amount"));
        orderService.prepareForceRefund(id, amount, SecurityUtils.getUserId(), reason);
        paymentService.refundByOrderId(id, amount, "后台强制退款：" + reason);
        return R.ok();
    }

    /** 只有数据库角色为管理员或客服的账号能操作。 */
    private void requireStaff() {
        Admin admin = adminService.getById(SecurityUtils.getUserId());
        String code = admin == null ? "" : AdminRoleCodes.toCode(admin.getRole());
        if (!"ADMIN".equals(code) && !"CS".equals(code)) {
            throw new BusinessException("无权操作");
        }
    }

    private BigDecimal parseAmount(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException("请填写退款金额");
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            throw new BusinessException("退款金额格式不正确");
        }
    }

    @PostMapping("/{id}/confirm")
    public R<Void> confirm(@PathVariable Long id) {
        orderService.manualConfirmOrder(id, SecurityUtils.getUserId(), "CS");
        return R.ok();
    }

    /** 客服查看用户消费榜单（复用统计 Mapper） */
    @GetMapping("/spending-rank")
    public R<java.util.List<java.util.Map<String, Object>>> spendingRank(
            @RequestParam(value = "limit", defaultValue = "50") int limit) {
        return R.ok(statsMapper.userSpendingRank(Math.min(limit, 200)));
    }
}
