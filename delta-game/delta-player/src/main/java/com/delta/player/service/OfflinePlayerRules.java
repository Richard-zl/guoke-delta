package com.delta.player.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 线下签约打手的到手金额与服务费计算。
 * 线上打手按「订单金额 × (1 − 抽成比例)」分成，线下打手按「订单金额 × 配置比例」分成。
 */
public final class OfflinePlayerRules {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal DEFAULT_OFFLINE_RATE = new BigDecimal("0.7");

    private OfflinePlayerRules() {
    }

    /** 该人的分成比例。平分按人数均摊，四六 0.4，三七 0.3。 */
    public static BigDecimal shareRatio(String splitType, int teammateCount) {
        String type = splitType == null ? "FIFTY_FIFTY" : splitType;
        return switch (type) {
            case "FORTY_SIXTY" -> new BigDecimal("0.4");
            case "THIRTY_SEVENTY" -> new BigDecimal("0.3");
            default -> BigDecimal.ONE.divide(BigDecimal.valueOf(teammateCount + 1L), 4, RoundingMode.HALF_UP);
        };
    }

    /**
     * 到手金额，四舍五入到分。
     * 线下乘配置的到手比例，线上乘 (1 − 抽成比例)。
     */
    public static BigDecimal income(BigDecimal orderAmount, BigDecimal shareRatio, boolean offline,
                                    BigDecimal commissionRate, BigDecimal offlineRate) {
        BigDecimal amount = orderAmount == null ? ZERO : orderAmount;
        BigDecimal ratio = shareRatio == null ? ZERO : shareRatio;
        BigDecimal base = offline
                ? (offlineRate == null ? DEFAULT_OFFLINE_RATE : offlineRate)
                : BigDecimal.ONE.subtract(commissionRate == null ? ZERO : commissionRate);
        return amount.multiply(base).multiply(ratio).setScale(2, RoundingMode.HALF_UP);
    }

    /** 线下服务费 = 线上份额 − 实际到手，不为负，四舍五入到分。 */
    public static BigDecimal serviceFee(BigDecimal onlineIncome, BigDecimal actualIncome) {
        BigDecimal online = onlineIncome == null ? ZERO : onlineIncome;
        BigDecimal actual = actualIncome == null ? ZERO : actualIncome;
        BigDecimal fee = online.subtract(actual);
        return (fee.signum() > 0 ? fee : ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /** 解析配置比例，空值、格式错误或超出 0~1 时返回 fallback。 */
    public static BigDecimal parseRate(String raw, BigDecimal fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            BigDecimal rate = new BigDecimal(raw.trim());
            if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
                return fallback;
            }
            return rate;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    /** 有线下打手参与时，自定义固定金额分成的拒绝原因；允许时返回 null。 */
    public static String customSplitBlocked(boolean anyOffline) {
        return anyOffline ? "线下签约打手只能使用比例分成" : null;
    }
}
