package com.delta.player.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class OfflinePlayerRulesTest {

    @Test
    void evenSplit_oneOffline() {
        // 100 元、抽成 20%、两人平分：线上 40，线下 35，服务费 5
        BigDecimal ratio = OfflinePlayerRules.shareRatio("FIFTY_FIFTY", 1);
        BigDecimal online = OfflinePlayerRules.income(new BigDecimal("100"), ratio, false,
                new BigDecimal("0.2"), new BigDecimal("0.7"));
        BigDecimal offline = OfflinePlayerRules.income(new BigDecimal("100"), ratio, true,
                new BigDecimal("0.2"), new BigDecimal("0.7"));
        assertEquals(new BigDecimal("40.00"), online);
        assertEquals(new BigDecimal("35.00"), offline);
        assertEquals(new BigDecimal("5.00"), OfflinePlayerRules.serviceFee(online, offline));
    }

    @Test
    void fortySixty_offlineTakesForty() {
        // 四六开线下拿 40%：100 × 70% × 0.4 = 28
        BigDecimal ratio = OfflinePlayerRules.shareRatio("FORTY_SIXTY", 1);
        BigDecimal income = OfflinePlayerRules.income(new BigDecimal("100"), ratio, true,
                new BigDecimal("0.2"), new BigDecimal("0.7"));
        assertEquals(new BigDecimal("28.00"), income);
    }

    @Test
    void thirtySeventy_offlineTakesThirty() {
        // 三七开线下拿 30%：100 × 70% × 0.3 = 21
        BigDecimal ratio = OfflinePlayerRules.shareRatio("THIRTY_SEVENTY", 1);
        BigDecimal income = OfflinePlayerRules.income(new BigDecimal("100"), ratio, true,
                new BigDecimal("0.2"), new BigDecimal("0.7"));
        assertEquals(new BigDecimal("21.00"), income);
    }

    @Test
    void serviceFee_neverNegative() {
        assertEquals(new BigDecimal("0.00"),
                OfflinePlayerRules.serviceFee(new BigDecimal("30"), new BigDecimal("35")));
    }

    @Test
    void parseRate_fallsBackOnBadInput() {
        assertEquals(new BigDecimal("0.7"), OfflinePlayerRules.parseRate(null, new BigDecimal("0.7")));
        assertEquals(new BigDecimal("0.7"), OfflinePlayerRules.parseRate("abc", new BigDecimal("0.7")));
        assertEquals(new BigDecimal("0.7"), OfflinePlayerRules.parseRate("1.5", new BigDecimal("0.7")));
        assertEquals(new BigDecimal("0.65"), OfflinePlayerRules.parseRate("0.65", new BigDecimal("0.7")));
    }

    @Test
    void customSplit_blockedWhenOffline() {
        assertNotNull(OfflinePlayerRules.customSplitBlocked(true));
        assertNull(OfflinePlayerRules.customSplitBlocked(false));
    }
}
