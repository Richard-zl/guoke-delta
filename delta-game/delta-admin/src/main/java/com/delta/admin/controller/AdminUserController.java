package com.delta.admin.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.delta.common.annotation.OpLog;
import com.delta.common.domain.PageQuery;
import com.delta.common.domain.R;
import com.delta.common.exception.BusinessException;
import com.delta.common.entity.UserCoupon;
import com.delta.common.service.CouponService;
import com.delta.common.util.QueryDateUtils;
import com.delta.order.entity.Order;
import com.delta.order.service.OrderService;
import com.delta.pay.entity.Payment;
import com.delta.pay.entity.Transaction;
import com.delta.pay.service.PaymentService;
import com.delta.pay.service.TransactionService;
import com.delta.user.dto.UserListQuery;
import com.delta.user.entity.User;
import com.delta.user.entity.Wallet;
import com.delta.user.service.UserQueryBuilder;
import com.delta.user.service.UserService;
import com.delta.user.service.WalletService;
import com.delta.user.service.PointsService;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/admin/user")
@RequiredArgsConstructor
public class AdminUserController {
    private final UserService userService;
    private final WalletService walletService;
    private final OrderService orderService;
    private final TransactionService transactionService;
    private final PaymentService paymentService;
    private final PointsService pointsService;
    private final CouponService couponService;

    @GetMapping("/list")
    public R<Page<User>> list(PageQuery query,
                              @RequestParam(value = "keyword", required = false) String keyword,
                              @RequestParam(value = "status", required = false) Integer status,
                              @RequestParam(value = "levelCode", required = false) String levelCode,
                              @RequestParam(value = "userId", required = false) Long userId,
                              @RequestParam(value = "createdAtStart", required = false) String createdAtStart,
                              @RequestParam(value = "createdAtEnd", required = false) String createdAtEnd) {
        UserListQuery listQuery = new UserListQuery();
        listQuery.setKeyword(keyword);
        listQuery.setStatus(status);
        listQuery.setLevelCode(levelCode);
        listQuery.setUserId(userId);
        listQuery.setCreatedAtStart(QueryDateUtils.parseStart(createdAtStart));
        listQuery.setCreatedAtEnd(QueryDateUtils.parseEnd(createdAtEnd));

        Page<User> page = userService.page(
                new Page<>(query.getPageNum(), query.getPageSize()),
                UserQueryBuilder.build(listQuery));
        for (User u : page.getRecords()) {
            Wallet wallet = walletService.getByUserId(u.getId());
            u.setBalance(wallet != null ? wallet.getBalance() : java.math.BigDecimal.ZERO);
            u.setAvailableCouponCount(couponService.getUserCouponCount(u.getId()));
        }
        return R.ok(page);
    }

    @GetMapping("/{id}")
    public R<Map<String, Object>> detail(@PathVariable Long id) {
        Map<String, Object> data = new HashMap<>();
        data.put("user", userService.getById(id));
        data.put("wallet", walletService.getByUserId(id));
        long orderCount = orderService.count(new LambdaQueryWrapper<Order>().eq(Order::getUserId, id));
        data.put("orderCount", orderCount);
        return R.ok(data);
    }

    /**
     * 用户资金流水查询（充值、充值赠送、订单支付、退款、管理员调账、首单返还/回收等全量可追溯）
     */
    @GetMapping("/transactions")
    public R<Page<Map<String, Object>>> transactions(PageQuery query,
                                                     @RequestParam(value = "userId", required = false) Long userId,
                                                     @RequestParam(value = "keyword", required = false) String keyword,
                                                     @RequestParam(value = "type", required = false) String type,
                                                     @RequestParam(value = "startDate", required = false) String startDate,
                                                     @RequestParam(value = "endDate", required = false) String endDate) {
        LambdaQueryWrapper<Transaction> wrapper = new LambdaQueryWrapper<Transaction>()
                .eq(Transaction::getUserType, "USER")
                .orderByDesc(Transaction::getId);

        if (userId != null) {
            wrapper.eq(Transaction::getUserId, userId);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            List<User> matchedUsers = userService.list(new LambdaQueryWrapper<User>()
                    .select(User::getId)
                    .and(w -> w.like(User::getNickname, kw).or().like(User::getPhone, kw)));
            if (matchedUsers.isEmpty()) {
                Page<Map<String, Object>> empty = new Page<>(query.getPageNum(), query.getPageSize(), 0);
                empty.setRecords(Collections.emptyList());
                return R.ok(empty);
            }
            wrapper.in(Transaction::getUserId, matchedUsers.stream().map(User::getId).toList());
        }
        if (type != null && !type.isBlank()) {
            wrapper.eq(Transaction::getType, type.trim());
        }
        LocalDateTime start = QueryDateUtils.parseStart(startDate);
        LocalDateTime end = QueryDateUtils.parseEnd(endDate);
        if (start != null) {
            wrapper.ge(Transaction::getCreatedAt, start);
        }
        if (end != null) {
            wrapper.le(Transaction::getCreatedAt, end);
        }

        Page<Transaction> txPage = transactionService.page(new Page<>(query.getPageNum(), query.getPageSize()), wrapper);
        List<Transaction> records = txPage.getRecords();
        if (records.isEmpty()) {
            Page<Map<String, Object>> empty = new Page<>(txPage.getCurrent(), txPage.getSize(), txPage.getTotal());
            empty.setRecords(Collections.emptyList());
            return R.ok(empty);
        }

        // 批量补齐用户信息、关联订单号、关联支付单号，避免 N+1 查询
        Set<Long> userIds = records.stream().map(Transaction::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, User> userMap = userIds.isEmpty() ? Collections.emptyMap()
                : userService.listByIds(userIds).stream().collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a));

        Set<Long> orderIds = records.stream().map(Transaction::getRelatedOrderId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> orderNoMap = orderIds.isEmpty() ? Collections.emptyMap()
                : orderService.listByIds(orderIds).stream().collect(Collectors.toMap(Order::getId, Order::getOrderNo, (a, b) -> a));

        Set<Long> paymentIds = records.stream().map(Transaction::getRelatedPaymentId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> paymentNoMap = paymentIds.isEmpty() ? Collections.emptyMap()
                : paymentService.listByIds(paymentIds).stream().collect(Collectors.toMap(Payment::getId, Payment::getPaymentNo, (a, b) -> a));

        List<Map<String, Object>> rows = records.stream().map(t -> {
            Map<String, Object> row = new HashMap<>();
            row.put("id", t.getId());
            row.put("type", t.getType());
            row.put("userId", t.getUserId());
            User u = userMap.get(t.getUserId());
            row.put("userNickname", u != null ? u.getNickname() : "");
            row.put("userPhone", u != null ? u.getPhone() : "");
            row.put("amount", t.getAmount());
            row.put("balanceBefore", t.getBalanceBefore());
            row.put("balanceAfter", t.getBalanceAfter());
            row.put("relatedOrderId", t.getRelatedOrderId());
            row.put("orderNo", t.getRelatedOrderId() != null ? orderNoMap.get(t.getRelatedOrderId()) : null);
            row.put("relatedPaymentId", t.getRelatedPaymentId());
            row.put("paymentNo", t.getRelatedPaymentId() != null ? paymentNoMap.get(t.getRelatedPaymentId()) : null);
            row.put("remark", t.getRemark());
            row.put("createdAt", t.getCreatedAt());
            return row;
        }).toList();

        Page<Map<String, Object>> result = new Page<>(txPage.getCurrent(), txPage.getSize(), txPage.getTotal());
        result.setRecords(rows);
        return R.ok(result);
    }

    @OpLog(module = "user", operation = "更新用户状态")
    @PutMapping("/{id}/status")
    public R<Void> updateStatus(@PathVariable Long id, @RequestParam("status") Integer status) {
        User user = new User();
        user.setId(id);
        user.setStatus(status);
        userService.updateById(user);
        return R.ok();
    }

    @OpLog(module = "user", operation = "调整用户余额")
    @PutMapping("/{id}/balance")
    @Transactional(rollbackFor = Exception.class)
    public R<Void> adjustBalance(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        BigDecimal amount = new BigDecimal(body.get("amount").toString());
        String remark = body.getOrDefault("remark", "").toString();
        if (amount.compareTo(BigDecimal.ZERO) == 0) {
            throw new BusinessException("调整金额不能为0");
        }

        Wallet wallet = walletService.getByUserId(id);
        if (wallet == null) {
            walletService.initWallet(id);
            wallet = walletService.getByUserId(id);
        }

        BigDecimal balanceBefore = wallet.getBalance();
        BigDecimal balanceAfter = balanceBefore.add(amount);
        if (balanceAfter.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("调整后余额不能为负数");
        }

        wallet.setBalance(balanceAfter);
        walletService.updateById(wallet);

        String type = amount.compareTo(BigDecimal.ZERO) > 0 ? "ADMIN_RECHARGE" : "ADMIN_DEDUCT";
        String action = amount.compareTo(BigDecimal.ZERO) > 0 ? "充值" : "扣款";
        transactionService.record(type, "USER", id, amount.abs(),
                balanceBefore, balanceAfter, null, null, null,
                "管理员调整: " + (remark.isEmpty() ? action : remark));

        // 后台储值赠积分（扣款不加分）
        if (amount.compareTo(BigDecimal.ZERO) > 0) {
            pointsService.addPointsByRecharge(id, amount);
        }

        String detail = action + " ¥" + money(amount.abs()) + "，" + userLabel(id)
                + "，余额 " + money(balanceBefore) + " → " + money(balanceAfter);
        if (!remark.isEmpty()) {
            detail += "，原因：" + remark;
        }
        setOpLogDetail(detail);
        return R.ok();
    }

    /**
     * 调整用户当前积分（不影响总积分与等级）
     */
    @OpLog(module = "user", operation = "调整当前积分")
    @PostMapping("/{id}/points/current")
    public R<Void> adjustCurrentPoints(@PathVariable Long id,
                                       @RequestParam Integer points,
                                       @RequestParam(required = false) String remark) {
        if (points == null || points == 0) {
            throw new BusinessException("调整积分不能为0");
        }
        pointsService.adminAdjustCurrentPoints(id, points, remark);
        setOpLogDetail(pointsDetail("当前积分", points, id, remark));
        return R.ok();
    }

    /**
     * 调整用户总积分（影响会员等级）
     */
    @OpLog(module = "user", operation = "调整总积分")
    @PostMapping("/{id}/points/total")
    public R<Void> adjustTotalPoints(@PathVariable Long id,
                                     @RequestParam Integer points,
                                     @RequestParam(required = false) String remark) {
        if (points == null || points == 0) {
            throw new BusinessException("调整积分不能为0");
        }
        pointsService.adminAdjustTotalPoints(id, points, remark);
        setOpLogDetail(pointsDetail("总积分", points, id, remark));
        return R.ok();
    }

    /**
     * 兼容旧接口：同时调整当前积分与总积分
     */
    @OpLog(module = "user", operation = "调整积分")
    @PostMapping("/{id}/points")
    public R<Void> adjustPoints(@PathVariable Long id,
                                @RequestParam Integer points,
                                @RequestParam(required = false) String remark) {
        pointsService.adminAdjustPoints(id, points, remark);
        setOpLogDetail(pointsDetail("当前积分和总积分", points, id, remark));
        return R.ok();
    }

    /**
     * 发放优惠券给用户
     */
    @OpLog(module = "user", operation = "发放优惠券")
    @PostMapping("/{id}/coupon")
    public R<Void> grantCoupon(@PathVariable Long id,
                               @RequestParam(required = false) Long couponId,
                               @RequestParam(required = false) BigDecimal discountZhe,
                               @RequestParam(required = false) String remark) {
        String couponText;
        if (discountZhe != null) {
            couponService.adminGrantDiscount(id, discountZhe, remark);
            couponText = "发放 " + discountZhe.stripTrailingZeros().toPlainString() + " 折优惠券";
        } else if (couponId != null) {
            couponService.adminGrantCoupon(id, couponId, remark);
            couponText = "发放优惠券模板 " + couponId;
        } else {
            throw new BusinessException("请选择折扣");
        }
        String detail = couponText + "，" + userLabel(id);
        if (remark != null && !remark.isBlank()) {
            detail += "，原因：" + remark;
        }
        setOpLogDetail(detail);
        return R.ok();
    }

    /**
     * 查询用户优惠券列表
     */
    @GetMapping("/{id}/coupons")
    public R<Page<UserCoupon>> listUserCoupons(@PathVariable Long id,
                                               PageQuery query,
                                               @RequestParam(required = false) String status) {
        return R.ok(couponService.getUserCouponPage(id, query, status));
    }

    /**
     * 失效用户优惠券
     */
    @OpLog(module = "user", operation = "失效优惠券")
    @PutMapping("/{id}/coupons/{userCouponId}/revoke")
    public R<Void> revokeCoupon(@PathVariable Long id, @PathVariable Long userCouponId) {
        couponService.adminRevokeCoupon(id, userCouponId);
        setOpLogDetail("失效优惠券，用户券ID:" + userCouponId + "，" + userLabel(id));
        return R.ok();
    }

    private String pointsDetail(String account, int points, Long userId, String remark) {
        String action = points > 0 ? "增加" : "减少";
        String detail = action + account + " " + Math.abs(points) + "，" + userLabel(userId);
        if (remark != null && !remark.isBlank()) {
            detail += "，原因：" + remark;
        }
        return detail;
    }

    private String userLabel(Long id) {
        User user = userService.getById(id);
        String name = user == null || user.getNickname() == null || user.getNickname().isBlank()
                ? "用户" : user.getNickname();
        return name + "（ID:" + id + "）";
    }

    private static String money(BigDecimal value) {
        if (value == null) {
            return "0.00";
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private void setOpLogDetail(String detail) {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) {
            return;
        }
        attrs.getRequest().setAttribute("opLogDetail", detail);
    }
}