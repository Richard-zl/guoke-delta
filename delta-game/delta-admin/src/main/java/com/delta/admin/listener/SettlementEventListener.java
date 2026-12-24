package com.delta.admin.listener;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.delta.common.event.OrderConfirmedEvent;
import com.delta.common.exception.BusinessException;
import com.delta.order.entity.Order;
import com.delta.order.entity.OrderPlayer;
import com.delta.order.service.OrderAmounts;
import com.delta.order.service.OrderPlayerService;
import com.delta.order.service.OrderService;
import com.delta.player.entity.Player;
import com.delta.player.entity.PlayerReferral;
import com.delta.player.entity.PlayerWallet;
import com.delta.player.service.OfflinePlayerRules;
import com.delta.player.service.PlayerReferralRules;
import com.delta.player.service.PlayerReferralService;
import com.delta.player.service.PlayerService;
import com.delta.player.service.PlayerWalletService;
import com.delta.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单确认后记待入账 —— 累加 pending_balance，到期由定时任务释放到可提现余额
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SettlementEventListener {

    private final OrderService orderService;
    private final OrderPlayerService orderPlayerService;
    private final PlayerWalletService playerWalletService;
    private final PlayerReferralService playerReferralService;
    private final PlayerService playerService;
    private final SysConfigService sysConfigService;

    @EventListener
    @Transactional(rollbackFor = Exception.class)
    public void onOrderConfirmed(OrderConfirmedEvent event) {
        Long orderId = event.getOrderId();
        Order order = orderService.getById(orderId);
        if (order == null || order.getPlayerId() == null) {
            log.warn("结算跳过: 订单不存在或无打手, orderId={}", orderId);
            return;
        }
        // 防止重复结算（已入账或已记待入账）
        if (order.getSettled() != null && (order.getSettled() == 1 || order.getSettled() == 2)) {
            log.warn("结算跳过: 订单已结算或待入账, orderId={}, settled={}", orderId, order.getSettled());
            return;
        }

        // 优先使用订单下单时快照的抽佣比例，否则从系统配置读取
        BigDecimal commissionRate;
        if (order.getCommissionRate() != null) {
            commissionRate = order.getCommissionRate();
        } else {
            String rateStr = sysConfigService.getConfigValue("settlement.commission_rate", "0.2");
            commissionRate = new BigDecimal(rateStr);
        }

        BigDecimal orderAmount = OrderAmounts.settleBase(order);
        BigDecimal commission = orderAmount.multiply(commissionRate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal playerTotalIncome = orderAmount.subtract(commission);
        // 介绍费从俱乐部抽成里出，不改变打手池
        applyReferral(order, orderAmount, commission);

        Long primaryPlayerId = order.getPlayerId();

        // 查询队友记录（ACCEPTED 状态的 TEAMMATE）
        List<OrderPlayer> teammates = orderPlayerService.list(new LambdaQueryWrapper<OrderPlayer>()
                .eq(OrderPlayer::getOrderId, orderId)
                .eq(OrderPlayer::getRole, "TEAMMATE")
                .eq(OrderPlayer::getStatus, "ACCEPTED"));

        // 线下打手到手比例，配置缺失或非法时用 0.7
        BigDecimal offlineRate = OfflinePlayerRules.parseRate(
                sysConfigService.getConfigValue("settlement.offline_player_rate", "0.7"),
                new BigDecimal("0.7"));

        // 给每位队友记待入账，同时累计队友分成比例，留给主打手
        BigDecimal teammateRatioSum = BigDecimal.ZERO;
        for (OrderPlayer tm : teammates) {
            BigDecimal ratio = OfflinePlayerRules.shareRatio(tm.getSplitType(), teammates.size());
            teammateRatioSum = teammateRatioSum.add(ratio);
            settleOne(tm, orderAmount, ratio, commissionRate, offlineRate, orderId, "队友分成");
            log.info("队友待入账: orderId={}, playerId={}, 分成={}, 线下服务费={}",
                    orderId, tm.getPlayerId(), tm.getSettleAmount(), tm.getOfflineServiceFee());
        }

        // 主打手 order_player 必须存在，否则释放无法对账；缺失则整单回滚
        List<OrderPlayer> primaryOps = orderPlayerService.list(new LambdaQueryWrapper<OrderPlayer>()
                .eq(OrderPlayer::getOrderId, orderId)
                .eq(OrderPlayer::getPlayerId, primaryPlayerId)
                .eq(OrderPlayer::getRole, "PRIMARY")
                .orderByDesc(OrderPlayer::getId)
                .last("LIMIT 1"));
        if (primaryOps.isEmpty()) {
            log.error("结算失败: 主打手 order_player 缺失, orderId={}, playerId={}", orderId, primaryPlayerId);
            throw new BusinessException("结算失败: 主打手 order_player 缺失");
        }

        // 主打手分成比例 = 1 − 各队友比例之和
        OrderPlayer primaryOp = primaryOps.get(0);
        BigDecimal primaryRatio = BigDecimal.ONE.subtract(teammateRatioSum);
        settleOne(primaryOp, orderAmount, primaryRatio, commissionRate, offlineRate, orderId, "主打手");
        BigDecimal primaryIncome = primaryOp.getSettleAmount();

        // 标记订单待入账，设置预计可入账时间
        int delayDays = Integer.parseInt(sysConfigService.getConfigValue("settlement.delay_days", "5"));
        LocalDateTime confirmTime = order.getConfirmTime() != null ? order.getConfirmTime() : LocalDateTime.now();
        order.setSettled(2);
        // 结算金额按各参与人实际到手合计，线下服务费不计入
        BigDecimal settledTotal = teammates.stream()
                .map(op -> op.getSettleAmount() == null ? BigDecimal.ZERO : op.getSettleAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .add(primaryIncome == null ? BigDecimal.ZERO : primaryIncome);
        order.setSettleAmount(settledTotal);
        order.setSettleAvailableAt(confirmTime.plusDays(delayDays));
        orderService.updateById(order);

        log.info("订单待入账完成: orderId={}, 订单金额={}, 抽成={}, 打手总收入={}, 主打手实得={}, 队友数={}, settleAvailableAt={}",
                orderId, orderAmount, commission, playerTotalIncome, primaryIncome, teammates.size(),
                order.getSettleAvailableAt());
    }

    /**
     * 客户有有效介绍人且介绍人状态正常时，把介绍费记入待入账并快照到订单。
     * 没有绑定、介绍人冻结或介绍费为 0 时不改订单。
     */
    private void applyReferral(Order order, BigDecimal orderAmount, BigDecimal commission) {
        PlayerReferral binding = playerReferralService.activeForSettlement(order.getUserId());
        if (binding == null) {
            return;
        }
        BigDecimal fee = PlayerReferralRules.referralFee(orderAmount, binding.getRate(), commission);
        if (fee.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        creditPending(binding.getPlayerId(), fee, order.getId(),
                String.format("转介绍分成，订单%s，介绍费¥%s", order.getOrderNo(), fee.toPlainString()));
        order.setReferralPlayerId(binding.getPlayerId());
        order.setReferralRate(binding.getRate());
        order.setReferralAmount(fee);
        order.setReferralClawedAmount(BigDecimal.ZERO);
    }

    /**
     * 按是否线下计算到手金额与服务费，记待入账并写回参与记录。
     * 线上按 (1 − 抽成比例) 为基数，线下按配置的到手比例为基数。
     */
    private void settleOne(OrderPlayer op, BigDecimal orderAmount, BigDecimal ratio,
                           BigDecimal commissionRate, BigDecimal offlineRate, Long orderId, String label) {
        boolean offline = isOffline(op.getPlayerId());
        BigDecimal onlineShare = OfflinePlayerRules.income(orderAmount, ratio, false, commissionRate, offlineRate);
        BigDecimal actual = offline
                ? OfflinePlayerRules.income(orderAmount, ratio, true, commissionRate, offlineRate)
                : onlineShare;
        if (actual.signum() > 0) {
            creditPending(op.getPlayerId(), actual, orderId,
                    String.format("%s: 订单金额¥%s, 实得¥%s", label, orderAmount.toPlainString(), actual.toPlainString()));
        }
        // 确认时只写 settleAmount，settledAt 留空待入账任务再写
        op.setSettleAmount(actual);
        op.setOfflineServiceFee(offline ? OfflinePlayerRules.serviceFee(onlineShare, actual) : null);
        orderPlayerService.updateById(op);
    }

    /** 打手是否线下签约。 */
    private boolean isOffline(Long playerId) {
        Player player = playerService.getById(playerId);
        return player != null && Integer.valueOf(1).equals(player.getOfflineSigned());
    }

    /**
     * 给指定打手累加待入账余额（不改 balance / totalIncome，不写 INCOME 流水）
     */
    private void creditPending(Long playerId, BigDecimal income, Long orderId, String remark) {
        PlayerWallet wallet = playerWalletService.getByPlayerId(playerId);
        if (wallet == null) {
            playerWalletService.initWallet(playerId);
            wallet = playerWalletService.getByPlayerId(playerId);
        }
        if (wallet.getPendingBalance() == null) {
            wallet.setPendingBalance(BigDecimal.ZERO);
        }
        wallet.setPendingBalance(wallet.getPendingBalance().add(income));
        playerWalletService.updateById(wallet);
        log.info("记待入账: orderId={}, playerId={}, amount={}, remark={}",
                orderId, playerId, income, remark);
    }
}
