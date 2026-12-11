# 后台强制改派与强制退款 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** admin 和 cs 账号能在订单进行阶段直接改派打手或按自定义金额退款，不需要打手或客户配合。

**Architecture:** 两个操作的状态判断和金额校验放在新建的 `OrderForceRules`。强制改派复用 `OrderService.assignOrder`，强制退款复用 `PaymentService.refund`。权限在控制器里查 `admin` 表的真实角色，不依赖 token 角色。

**Tech Stack:** Java 17、Spring Boot、MyBatis-Plus、Vue3 管理端、JUnit 5。

## Global Constraints

- 覆盖状态：`PAID`、`ASSIGNED`、`ACCEPTED`、`WAITING_TEAMMATE`、`IN_PROGRESS`、`COMPLETED`。
- 强制改派在 `PAID`、`ASSIGNED` 直接走现有 `assignOrder`；其余覆盖状态先清空打手退回 `PAID`，再走 `assignOrder`。
- 强制退款金额大于 0 且不超过订单金额，退款后订单结束为已退款。
- 原因必填。
- 只有数据库角色为 admin（含 both）或 cs 的账号可以操作。
- 执行时关闭该订单未处理的退款申请和换人申请。
- 不覆盖 `DISPUTED`、`ARBITRATED`、`CONFIRMED`、`REVIEWED`、`CANCELLED`、`REFUNDING`、`REFUNDED`、`PENDING_PAYMENT`。

---

### Task 1: 状态与金额规则

**Files:**
- Create: `delta-game/delta-order/src/main/java/com/delta/order/service/OrderForceRules.java`
- Test: `delta-game/delta-order/src/test/java/com/delta/order/service/OrderForceRulesTest.java`

**Interfaces:**
- Produces:
  - `OrderForceRules.FORCE_STATUSES` 覆盖状态集合
  - `OrderForceRules.reassignAllowed(String status)` 返回拒绝原因，允许时 null
  - `OrderForceRules.needsReset(String status)` 改派前是否要先清空打手
  - `OrderForceRules.refundAllowed(String status, BigDecimal amount, BigDecimal paidAmount)` 返回拒绝原因，允许时 null

- [ ] **Step 1: 写失败测试**

```java
package com.delta.order.service;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class OrderForceRulesTest {

    @Test
    void 进行中可以强制改派且需要先清空() {
        assertNull(OrderForceRules.reassignAllowed("IN_PROGRESS"));
        assertTrue(OrderForceRules.needsReset("IN_PROGRESS"));
    }

    @Test
    void 待接单改派不需要清空() {
        assertNull(OrderForceRules.reassignAllowed("PAID"));
        assertFalse(OrderForceRules.needsReset("PAID"));
    }

    @Test
    void 争议中不能改派() {
        assertNotNull(OrderForceRules.reassignAllowed("DISPUTED"));
    }

    @Test
    void 退款金额合法() {
        assertNull(OrderForceRules.refundAllowed("COMPLETED",
                new BigDecimal("50"), new BigDecimal("100")));
    }

    @Test
    void 退款金额超限或为零() {
        assertNotNull(OrderForceRules.refundAllowed("COMPLETED",
                new BigDecimal("150"), new BigDecimal("100")));
        assertNotNull(OrderForceRules.refundAllowed("COMPLETED",
                BigDecimal.ZERO, new BigDecimal("100")));
    }

    @Test
    void 已确认不能退款() {
        assertNotNull(OrderForceRules.refundAllowed("CONFIRMED",
                new BigDecimal("50"), new BigDecimal("100")));
    }
}
```

- [ ] **Step 2: 运行确认失败**

Run: `mvn -pl delta-order -am test -Dtest=OrderForceRulesTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: 编译失败，类不存在

- [ ] **Step 3: 实现**

```java
package com.delta.order.service;

import java.math.BigDecimal;
import java.util.Set;

/** 后台强制改派、强制退款的状态和金额判断。 */
public final class OrderForceRules {

    /** 允许强制操作的状态。 */
    public static final Set<String> FORCE_STATUSES = Set.of(
            "PAID", "ASSIGNED", "ACCEPTED", "WAITING_TEAMMATE", "IN_PROGRESS", "COMPLETED");

    /** 这两个状态的改派直接走现有指派，不用先清空打手。 */
    private static final Set<String> DIRECT_ASSIGN = Set.of("PAID", "ASSIGNED");

    private OrderForceRules() {
    }

    /** 当前状态能否强制改派，不能时返回原因。 */
    public static String reassignAllowed(String status) {
        return FORCE_STATUSES.contains(status) ? null : "当前状态不允许改派";
    }

    /** 改派前是否要先清空打手、退回待接单。 */
    public static boolean needsReset(String status) {
        return FORCE_STATUSES.contains(status) && !DIRECT_ASSIGN.contains(status);
    }

    /** 当前状态和金额能否强制退款，不能时返回原因。 */
    public static String refundAllowed(String status, BigDecimal amount, BigDecimal paidAmount) {
        if (!FORCE_STATUSES.contains(status)) {
            return "当前状态不允许退款";
        }
        if (amount == null || amount.signum() <= 0) {
            return "退款金额必须大于0";
        }
        BigDecimal paid = paidAmount == null ? BigDecimal.ZERO : paidAmount;
        if (amount.compareTo(paid) > 0) {
            return "退款金额不可超过订单金额";
        }
        return null;
    }
}
```

- [ ] **Step 4: 运行确认通过**

Run: `mvn -pl delta-order -am test -Dtest=OrderForceRulesTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS

- [ ] **Step 5: 提交**

```bash
git add delta-game/delta-order/src/main/java/com/delta/order/service/OrderForceRules.java \
        delta-game/delta-order/src/test/java/com/delta/order/service/OrderForceRulesTest.java
git commit -m "feat: 强制改派与退款的状态金额规则"
```

---

### Task 2: 强制改派服务

**Files:**
- Modify: `delta-game/delta-order/src/main/java/com/delta/order/service/OrderService.java`
- Modify: `delta-game/delta-order/src/main/java/com/delta/order/service/impl/OrderServiceImpl.java`

**Interfaces:**
- Consumes: `OrderForceRules.reassignAllowed`、`needsReset`；现有 `assignOrder`
- Produces: `OrderService.forceReassign(Long orderId, Long playerId, Long playerId2, String operatorType, Long operatorId, String reason)`

- [ ] **Step 1: 接口加方法**

`OrderService` 增加：

```java
/** 后台强制改派。进行中的订单先清空打手退回待接单，再按现有规则指派。 */
void forceReassign(Long orderId, Long playerId, Long playerId2,
                   String operatorType, Long operatorId, String reason);
```

- [ ] **Step 2: 实现**

`OrderServiceImpl` 注入 `PlayerReplaceRequestService`。实现：

```java
@Override
@Transactional(rollbackFor = Exception.class)
public void forceReassign(Long orderId, Long playerId, Long playerId2,
                          String operatorType, Long operatorId, String reason) {
    if (reason == null || reason.isBlank()) {
        throw new BusinessException("请填写改派原因");
    }
    Order order = getById(orderId);
    if (order == null) throw new BusinessException("订单不存在");
    String blocked = OrderForceRules.reassignAllowed(order.getStatus());
    if (blocked != null) throw new BusinessException(blocked);

    // 关掉还悬着的申请，避免改派后申请单状态对不上
    refundRequestService.closePendingAsApproved(orderId, operatorId, "强制改派，关闭退款申请");
    closePendingReplace(orderId, operatorId, "强制改派，关闭换人申请");

    if (OrderForceRules.needsReset(order.getStatus())) {
        resetToPaid(order, operatorId, reason);
    }
    assignOrder(orderId, playerId, playerId2, operatorType, operatorId);
}

/** 清空打手和队友，订单退回待接单。 */
private void resetToPaid(Order order, Long operatorId, String reason) {
    String from = order.getStatus();
    Long oldPlayerId = order.getPlayerId();
    orderPlayerService.update(null, new LambdaUpdateWrapper<OrderPlayer>()
            .eq(OrderPlayer::getOrderId, order.getId())
            .in(OrderPlayer::getStatus, "ACCEPTED", "INVITED")
            .set(OrderPlayer::getStatus, "REPLACED"));
    update(null, new LambdaUpdateWrapper<Order>()
            .eq(Order::getId, order.getId())
            .set(Order::getPlayerId, null)
            .set(Order::getPlayerName, null)
            .set(Order::getPlayerId2, null)
            .set(Order::getPlayerName2, null)
            .set(Order::getAssignTime, null)
            .set(Order::getAcceptTime, null)
            .set(Order::getStartTime, null)
            .set(Order::getCompleteTime, null)
            .set(Order::getTeammateDeadline, null)
            .set(Order::getAutoConfirmDeadline, null)
            .set(Order::getDesignatedPlayerId, null)
            .set(Order::getStatus, "PAID")
            .set(Order::getUpdatedAt, LocalDateTime.now()));
    addProgress(order.getId(), from, "PAID", "CS", operatorId, "强制改派，清空打手：" + reason);
    if (oldPlayerId != null) {
        eventPublisher.publishEvent(new BusinessEvent(this, "PLAYER_REPLACED",
                "PLAYER", oldPlayerId, order.getId(), "您已被更换，订单将由其他打手接手"));
    }
}

/** 关闭该订单未处理的换人申请。 */
private void closePendingReplace(Long orderId, Long operatorId, String remark) {
    playerReplaceRequestService.update(null, new LambdaUpdateWrapper<PlayerReplaceRequest>()
            .eq(PlayerReplaceRequest::getOrderId, orderId)
            .eq(PlayerReplaceRequest::getStatus, "PENDING")
            .set(PlayerReplaceRequest::getStatus, "REJECTED")
            .set(PlayerReplaceRequest::getOperatorId, operatorId)
            .set(PlayerReplaceRequest::getOperatorRemark, remark)
            .set(PlayerReplaceRequest::getProcessedAt, LocalDateTime.now()));
}
```

补上 `LambdaUpdateWrapper`、`PlayerReplaceRequest`、`PlayerReplaceRequestService` 的 import。

- [ ] **Step 3: 编译确认**

Run: `mvn -pl delta-order -am compile -DskipTests`
Expected: BUILD SUCCESS

- [ ] **Step 4: 提交**

```bash
git add delta-game/delta-order
git commit -m "feat: 订单强制改派"
```

---

### Task 3: 强制退款服务

**Files:**
- Modify: `delta-game/delta-order/src/main/java/com/delta/order/service/OrderService.java`
- Modify: `delta-game/delta-order/src/main/java/com/delta/order/service/impl/OrderServiceImpl.java`

**Interfaces:**
- Consumes: `OrderForceRules.refundAllowed`；`PaymentService.refund`
- Produces: `OrderService.forceRefund(Long orderId, BigDecimal amount, Long operatorId, String reason)`

退款的打款和状态流转都在 `PaymentService.refund` 里完成（转 `REFUNDING` 再转 `REFUNDED`，恢复优惠券），这里只做校验、关申请、通知。

- [ ] **Step 1: 接口加方法**

```java
/** 后台强制退款，支持自定义金额，退款后订单结束。 */
void forceRefund(Long orderId, BigDecimal amount, Long operatorId, String reason);
```

- [ ] **Step 2: 实现**

`delta-order` 的 pom 已有 `delta-pay` 依赖。`OrderServiceImpl` 注入 `PaymentService`：

```java
@Override
@Transactional(rollbackFor = Exception.class)
public void forceRefund(Long orderId, BigDecimal amount, Long operatorId, String reason) {
    if (reason == null || reason.isBlank()) {
        throw new BusinessException("请填写退款原因");
    }
    Order order = getById(orderId);
    if (order == null) throw new BusinessException("订单不存在");
    String blocked = OrderForceRules.refundAllowed(order.getStatus(), amount, order.getAmount());
    if (blocked != null) throw new BusinessException(blocked);

    Payment payment = paymentService.getOne(new LambdaQueryWrapper<Payment>()
            .eq(Payment::getOrderId, orderId)
            .eq(Payment::getStatus, "PAID")
            .last("LIMIT 1"));
    if (payment == null) throw new BusinessException("没有可退款的支付记录");

    Long playerId = order.getPlayerId();
    refundRequestService.closePendingAsApproved(orderId, operatorId, "强制退款：" + reason);
    closePendingReplace(orderId, operatorId, "强制退款，关闭换人申请");

    paymentService.refund(payment.getId(), amount, "后台强制退款：" + reason);

    eventPublisher.publishEvent(new BusinessEvent(this, "REFUND_APPROVED",
            "USER", order.getUserId(), orderId, "订单已退款 " + amount.toPlainString() + " 元"));
    if (playerId != null) {
        eventPublisher.publishEvent(new BusinessEvent(this, "ORDER_REFUNDED",
                "PLAYER", playerId, orderId, "订单已退款，原因：" + reason));
    }
}
```

补 `Payment`、`PaymentService` 的 import。`closePendingReplace` 来自 Task 2。

- [ ] **Step 3: 编译确认**

Run: `mvn -pl delta-order -am compile -DskipTests`
Expected: BUILD SUCCESS

- [ ] **Step 4: 提交**

```bash
git add delta-game/delta-order
git commit -m "feat: 订单强制退款"
```

---

### Task 4: 控制器与角色校验

**Files:**
- Modify: `delta-game/delta-admin/src/main/java/com/delta/admin/controller/AdminOrderController.java`
- Modify: `delta-game/delta-cs/src/main/java/com/delta/cs/controller/CsOrderController.java`

**Interfaces:**
- Consumes: `OrderService.forceReassign`、`forceRefund`；`AdminRoleCodes.toCode`

token 里运营、店长和管理员都是 ADMIN，所以要查 `admin` 表的真实角色。`delta-admin` 和 `delta-cs` 都依赖 `delta-system`。

- [ ] **Step 1: 管理端接口**

`AdminOrderController` 注入 `AdminService`，增加：

```java
@OpLog(module = "order", operation = "强制改派")
@PostMapping("/{id}/force-reassign/{playerId}")
public R<Void> forceReassign(@PathVariable Long id, @PathVariable Long playerId,
                             @RequestParam(required = false) Long playerId2,
                             @RequestBody Map<String, String> body) {
    requireStaff();
    orderService.forceReassign(id, playerId, playerId2, "ADMIN",
            SecurityUtils.getUserId(), body.get("reason"));
    return R.ok();
}

@OpLog(module = "order", operation = "强制退款")
@PostMapping("/{id}/force-refund")
public R<Void> forceRefund(@PathVariable Long id, @RequestBody Map<String, String> body) {
    requireStaff();
    BigDecimal amount = new BigDecimal(body.get("amount"));
    orderService.forceRefund(id, amount, SecurityUtils.getUserId(), body.get("reason"));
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
```

- [ ] **Step 2: 客服端接口**

`CsOrderController` 加同样两个接口，路径前缀是 `/cs/order`，`forceReassign` 的 operatorType 传 `"CS"`。客服端的 token 角色已经是 CS，但同样走 `requireStaff`，防止运营、店长用管理员 token 调到客服路径。

- [ ] **Step 3: 编译确认**

Run: `mvn -pl delta-admin,delta-cs -am compile -DskipTests`
Expected: BUILD SUCCESS

- [ ] **Step 4: 提交**

```bash
git add delta-game/delta-admin delta-game/delta-cs
git commit -m "feat: 强制改派与退款接口，按真实角色校验"
```

---

### Task 5: 管理端入口

**Files:**
- Modify: `delta-admin-ui/src/utils/role.js`
- Modify: `delta-admin-ui/src/api/business.js`
- Modify: `delta-admin-ui/src/views/order/OrderList.vue`

**Interfaces:**
- Consumes: `POST /admin/order/{id}/force-reassign/{playerId}`、`POST /cs/order/{id}/force-reassign/{playerId}`、`POST /{admin|cs}/order/{id}/force-refund`

- [ ] **Step 1: 角色判断**

`role.js` 增加：

```javascript
/** 强制改派、强制退款：管理员、客服 */
export function canForceOrder(role) {
  const value = normalizeRole(role)
  return value === 'admin' || value === 'cs'
}
```

- [ ] **Step 2: 接口**

`business.js` 增加四个函数，路径按 admin/cs 分开，改派带 `playerId2` 查询参数，退款 body 为 `{ amount, reason }`，改派 body 为 `{ reason }`。

- [ ] **Step 3: 订单列表按钮**

`OrderList.vue`：

- 覆盖状态常量 `FORCE_STATUSES = ['PAID','ASSIGNED','ACCEPTED','WAITING_TEAMMATE','IN_PROGRESS','COMPLETED']`。
- `canForceOrder(userStore.role)` 为真且状态在覆盖范围内时，显示「强制改派」「强制退款」两个按钮。`PAID`、`ASSIGNED` 已有的「指派」「退款」按钮保留不动。
- 强制改派复用现有的选打手弹窗，提交时弹出原因输入框（`ElMessageBox.prompt`），原因必填，调用新接口。
- 强制退款在现有退款弹窗上加一个金额输入框，默认填订单金额，提交时校验大于 0 且不超过订单金额。

- [ ] **Step 4: 构建确认**

Run: `node_modules/.bin/vite build`（在 `delta-admin-ui` 目录）
Expected: built

- [ ] **Step 5: 提交**

```bash
git add delta-admin-ui/src
git commit -m "feat: 订单列表增加强制改派与强制退款"
```
