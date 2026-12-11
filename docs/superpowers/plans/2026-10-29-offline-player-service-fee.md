# 线下签约打手服务费 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 线下签约打手按配置的到手比例结算，差额记为线下服务费，线上打手结算保持不变。

**Architecture:** 纯计算放在新建的 `OfflinePlayerRules`。`SettlementEventListener` 结算时按每人是否线下选择基数。打手标记存在 `player` 表，比例存在 `sys_config`。邀请队友时拦截线下打手使用自定义固定金额。

**Tech Stack:** Java 17、Spring Boot、MyBatis-Plus、Flyway、Vue3 管理端、JUnit 5。

## Global Constraints

- 线下到手比例来自 `sys_config`，键 `settlement.offline_player_rate`，默认 0.7。缺失或无法解析时用 0.7。
- 线上打手到手 = 订单金额 × (1 − 抽成比例) × 分成比例。线下打手到手 = 订单金额 × 线下到手比例 × 分成比例。四舍五入到分。
- 线下服务费 = 按线上规则的份额 − 实际到手。小于等于 0 时记 0。
- 分成比例：平分为 1/(队友数+1)，四六为 0.4，三七为 0.3。
- 线下打手不能使用自定义固定金额分成。
- 标记和比例的修改只影响之后确认的订单。
- 不做退款扣回，不回溯已确认订单。

---

### Task 1: 线下分成计算规则

**Files:**
- Create: `delta-game/delta-player/src/main/java/com/delta/player/service/OfflinePlayerRules.java`
- Test: `delta-game/delta-player/src/test/java/com/delta/player/service/OfflinePlayerRulesTest.java`

**Interfaces:**
- Produces:
  - `OfflinePlayerRules.shareRatio(String splitType, int teammateCount)` 返回该人分成比例
  - `OfflinePlayerRules.income(BigDecimal orderAmount, BigDecimal shareRatio, boolean offline, BigDecimal commissionRate, BigDecimal offlineRate)` 返回到手金额
  - `OfflinePlayerRules.serviceFee(BigDecimal onlineIncome, BigDecimal actualIncome)` 返回线下服务费
  - `OfflinePlayerRules.parseRate(String raw, BigDecimal fallback)` 解析配置，失败返回 fallback
  - `OfflinePlayerRules.customSplitBlocked(boolean anyOffline)` 线下参与且用自定义金额时返回拒绝原因，否则 null

- [ ] **Step 1: 写失败测试**

```java
package com.delta.player.service;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class OfflinePlayerRulesTest {

    @Test
    void 两人平分_一人线下() {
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
    void 四六开_线下拿四成() {
        BigDecimal ratio = OfflinePlayerRules.shareRatio("FORTY_SIXTY", 1);
        BigDecimal income = OfflinePlayerRules.income(new BigDecimal("100"), ratio, true,
                new BigDecimal("0.2"), new BigDecimal("0.7"));
        assertEquals(new BigDecimal("28.00"), income);
    }

    @Test
    void 服务费不为负() {
        assertEquals(new BigDecimal("0.00"),
                OfflinePlayerRules.serviceFee(new BigDecimal("30"), new BigDecimal("35")));
    }

    @Test
    void 配置解析失败用默认() {
        assertEquals(new BigDecimal("0.7"), OfflinePlayerRules.parseRate("abc", new BigDecimal("0.7")));
        assertEquals(new BigDecimal("0.65"), OfflinePlayerRules.parseRate("0.65", new BigDecimal("0.7")));
    }

    @Test
    void 线下参与禁止自定义金额() {
        assertNotNull(OfflinePlayerRules.customSplitBlocked(true));
        assertNull(OfflinePlayerRules.customSplitBlocked(false));
    }
}
```

- [ ] **Step 2: 运行确认失败**

Run: `mvn -pl delta-player -am test -Dtest=OfflinePlayerRulesTest`
Expected: 编译失败，类不存在

- [ ] **Step 3: 实现规则**

```java
package com.delta.player.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 线下签约打手的到手金额与服务费计算。 */
public final class OfflinePlayerRules {

    private static final BigDecimal ZERO = BigDecimal.ZERO;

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

    /** 到手金额。线下乘配置比例，线上乘 (1 − 抽成比例)。 */
    public static BigDecimal income(BigDecimal orderAmount, BigDecimal shareRatio, boolean offline,
                                    BigDecimal commissionRate, BigDecimal offlineRate) {
        BigDecimal amount = orderAmount == null ? ZERO : orderAmount;
        BigDecimal ratio = shareRatio == null ? ZERO : shareRatio;
        BigDecimal base = offline
                ? (offlineRate == null ? new BigDecimal("0.7") : offlineRate)
                : BigDecimal.ONE.subtract(commissionRate == null ? ZERO : commissionRate);
        return amount.multiply(base).multiply(ratio).setScale(2, RoundingMode.HALF_UP);
    }

    /** 线下服务费，不为负。 */
    public static BigDecimal serviceFee(BigDecimal onlineIncome, BigDecimal actualIncome) {
        BigDecimal online = onlineIncome == null ? ZERO : onlineIncome;
        BigDecimal actual = actualIncome == null ? ZERO : actualIncome;
        BigDecimal fee = online.subtract(actual);
        return (fee.signum() > 0 ? fee : ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /** 解析配置比例，失败或越界返回 fallback。 */
    public static BigDecimal parseRate(String raw, BigDecimal fallback) {
        try {
            BigDecimal rate = new BigDecimal(raw.trim());
            if (rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
                return fallback;
            }
            return rate;
        } catch (Exception ex) {
            return fallback;
        }
    }

    /** 有线下打手参与时，自定义固定金额分成的拒绝原因。 */
    public static String customSplitBlocked(boolean anyOffline) {
        return anyOffline ? "线下签约打手只能使用比例分成" : null;
    }
}
```

- [ ] **Step 4: 运行确认通过**

Run: `mvn -pl delta-player -am test -Dtest=OfflinePlayerRulesTest`
Expected: PASS

- [ ] **Step 5: 提交**

```bash
git add delta-game/delta-player/src/main/java/com/delta/player/service/OfflinePlayerRules.java \
        delta-game/delta-player/src/test/java/com/delta/player/service/OfflinePlayerRulesTest.java
git commit -m "feat: 线下打手到手金额与服务费计算规则"
```

---

### Task 2: 打手标记与配置项

**Files:**
- Create: `delta-game/delta-admin/src/main/resources/db/migration/V20261029__offline_player.sql`
- Modify: `delta-game/delta-player/src/main/java/com/delta/player/entity/Player.java`

**Interfaces:**
- Produces: `Player.offlineSigned`（Integer，1 线下 0 线上），配置键 `settlement.offline_player_rate`

- [ ] **Step 1: 写迁移**

```sql
ALTER TABLE `player`
    ADD COLUMN `offline_signed` tinyint NOT NULL DEFAULT 0 COMMENT '是否线下签约: 1-是 0-否' AFTER `status`;

INSERT INTO `sys_config` (`config_key`, `config_name`, `config_value`, `value_type`, `config_group`, `remark`, `created_at`, `updated_at`)
SELECT 'settlement.offline_player_rate', '线下打手到手比例', '0.7', 'text', '结算配置',
       '0~1之间的小数，线下签约打手按订单金额乘该比例结算', NOW(), NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM `sys_config` WHERE `config_key` = 'settlement.offline_player_rate'
);
```

- [ ] **Step 2: 实体加字段**

在 `Player.status` 字段后加：

```java
    /** 是否线下签约: 1-是 0-否 */
    private Integer offlineSigned;
```

- [ ] **Step 3: 编译确认**

Run: `mvn -pl delta-player -am compile`
Expected: BUILD SUCCESS

- [ ] **Step 4: 提交**

```bash
git add delta-game/delta-admin/src/main/resources/db/migration/V20261029__offline_player.sql \
        delta-game/delta-player/src/main/java/com/delta/player/entity/Player.java
git commit -m "feat: 打手线下签约标记与到手比例配置"
```

---

### Task 3: 结算接入线下规则

**Files:**
- Modify: `delta-game/delta-order/src/main/java/com/delta/order/entity/OrderPlayer.java`
- Modify: `delta-game/delta-admin/src/main/resources/db/migration/V20261029__offline_player.sql`
- Modify: `delta-game/delta-admin/src/main/java/com/delta/admin/listener/SettlementEventListener.java`

**Interfaces:**
- Consumes: `OfflinePlayerRules.shareRatio`、`income`、`serviceFee`、`parseRate`；`Player.offlineSigned`
- Produces: `OrderPlayer.offlineServiceFee`

- [ ] **Step 1: 参与记录加字段**

在迁移文件追加：

```sql
ALTER TABLE `order_player`
    ADD COLUMN `offline_service_fee` decimal(10,2) DEFAULT NULL COMMENT '线下服务费' AFTER `settle_amount`;
```

`OrderPlayer` 的 `settleAmount` 后加：

```java
    /** 线下服务费 */
    private BigDecimal offlineServiceFee;
```

- [ ] **Step 2: 改结算逻辑**

`SettlementEventListener` 注入 `PlayerService`。队友和主打手都走 `settleOne`，主打手的分成比例等于 1 减去各队友比例。

```java
BigDecimal offlineRate = OfflinePlayerRules.parseRate(
        sysConfigService.getConfigValue("settlement.offline_player_rate", "0.7"),
        new BigDecimal("0.7"));

// 队友
BigDecimal teammateRatioSum = BigDecimal.ZERO;
for (OrderPlayer tm : teammates) {
    BigDecimal ratio = OfflinePlayerRules.shareRatio(tm.getSplitType(), teammates.size());
    teammateRatioSum = teammateRatioSum.add(ratio);
    settleOne(tm, orderAmount, ratio, commissionRate, offlineRate, orderId, "队友分成");
}

// 主打手
BigDecimal primaryRatio = BigDecimal.ONE.subtract(teammateRatioSum);
OrderPlayer primaryOp = primaryOps.get(0);
settleOne(primaryOp, orderAmount, primaryRatio, commissionRate, offlineRate, orderId, "主打手");

// 订单结算金额 = 各参与人实际到手之和
BigDecimal settled = teammates.stream()
        .map(op -> op.getSettleAmount() == null ? BigDecimal.ZERO : op.getSettleAmount())
        .reduce(BigDecimal.ZERO, BigDecimal::add)
        .add(primaryOp.getSettleAmount());
order.setSettleAmount(settled);
```

```java
/** 按是否线下计算到手金额、服务费，并记待入账。 */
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
    op.setSettleAmount(actual);
    op.setOfflineServiceFee(offline ? OfflinePlayerRules.serviceFee(onlineShare, actual) : null);
    orderPlayerService.updateById(op);
}

private boolean isOffline(Long playerId) {
    Player player = playerService.getById(playerId);
    return player != null && Integer.valueOf(1).equals(player.getOfflineSigned());
}
```

删掉原来的 `calcTeammateIncome`，队友循环里 `primaryIncome.subtract` 的旧逻辑一并移除。`CUSTOM` 分成不会进入结算：邀请时已被 Task 4 拦截。

- [ ] **Step 3: 编译确认**

Run: `mvn -pl delta-admin -am compile`
Expected: BUILD SUCCESS

- [ ] **Step 4: 提交**

```bash
git add delta-game/delta-order delta-game/delta-admin
git commit -m "feat: 结算按线下标记计算到手金额与服务费"
```

---

### Task 4: 邀请时拦截自定义金额

**Files:**
- Modify: `delta-game/delta-player/src/main/java/com/delta/player/controller/PlayerOrderController.java:232-246`

**Interfaces:**
- Consumes: `OfflinePlayerRules.customSplitBlocked`

- [ ] **Step 1: 加校验**

在 `inviteTeammate` 的自定义金额校验块开头加：

```java
if ("CUSTOM".equals(req.getSplitType())) {
    boolean anyOffline = isOfflineSigned(playerId) || isOfflineSigned(req.getInviteePlayerId());
    String blocked = OfflinePlayerRules.customSplitBlocked(anyOffline);
    if (blocked != null) {
        return R.fail(blocked);
    }
    // 原有金额校验保持不变
}

private boolean isOfflineSigned(Long playerId) {
    Player player = playerService.getById(playerId);
    return player != null && Integer.valueOf(1).equals(player.getOfflineSigned());
}
```

- [ ] **Step 2: 编译确认**

Run: `mvn -pl delta-player -am compile`
Expected: BUILD SUCCESS

- [ ] **Step 3: 提交**

```bash
git add delta-game/delta-player/src/main/java/com/delta/player/controller/PlayerOrderController.java
git commit -m "feat: 线下打手禁止自定义固定金额分成"
```

---

### Task 5: 管理端标记与展示

**Files:**
- Modify: `delta-game/delta-admin/src/main/java/com/delta/admin/controller/AdminPlayerController.java:168-177`
- Modify: `delta-admin-ui/src/views/player/PlayerList.vue`

**Interfaces:**
- Consumes: `Player.offlineSigned`

- [ ] **Step 1: 更新接口写入标记**

`updatePlayer` 增加：

```java
p.setOfflineSigned(body.getOfflineSigned() == null ? 0 : body.getOfflineSigned());
```

- [ ] **Step 2: 列表展示与编辑**

打手列表增加「签约」列，`offlineSigned === 1` 显示「线下」，否则「线上」。编辑弹窗加一个开关，提交时带上 `offlineSigned`。

- [ ] **Step 3: 本地启动管理端确认**

打开打手列表，切换一个打手的签约标记，刷新后状态保持。

- [ ] **Step 4: 提交**

```bash
git add delta-game/delta-admin delta-admin-ui/src/views/player/PlayerList.vue
git commit -m "feat: 后台可标记打手为线下签约"
```
