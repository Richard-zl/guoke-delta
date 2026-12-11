# 运营后台提现批量审核 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 运营后台可以勾选当前页待审核提现，一次同意或拒绝；单条同意不再强制上传打款凭证。

**Architecture:** 钱包变化、单号去重和批量计数放在 `delta-player` 的纯规则里，用 JUnit 覆盖。后台用独立事务逐条更新提现和钱包，批量接口只负责循环和汇总。页面去掉凭证必填，并加上当前页勾选。

**Tech Stack:** Java 17、Spring Boot、MyBatis-Plus、Vue 3、Element Plus、JUnit 5。

## Global Constraints

- 只改运营后台提现管理。客服小程序的提现审核不改。
- 单条同意仍走原弹窗。凭证、打款时间、备注都选填。时间空着时用服务器当前时间。
- 批量只处理当前页勾选的待审核记录。批量同意不收集凭证，打款时间用服务器当前时间。
- 批量拒绝共用一个原因，原因可以留空。
- 同意：冻结金额减少，可提现余额不动，流水金额为负数。拒绝：冻结金额减少，金额退回可提现余额，流水金额为正数。
- 每条独立事务。非待审核记为跳过。单条失败回滚该条并继续。重复单号只处理一次。
- 不主动提交 git，除非用户要求。

---

### Task 1: 审核规则与批量计数

**Files:**
- Create: `delta-game/delta-player/src/main/java/com/delta/player/service/WithdrawReviewRules.java`
- Create: `delta-game/delta-player/src/main/java/com/delta/player/service/WithdrawBatchRunner.java`
- Test: `delta-game/delta-player/src/test/java/com/delta/player/service/WithdrawReviewRulesTest.java`
- Test: `delta-game/delta-player/src/test/java/com/delta/player/service/WithdrawBatchRunnerTest.java`

**Interfaces:**
- Produces:
  - `WithdrawReviewRules.distinctIds(List<Long> ids)` 去重、去掉 null，保持原顺序
  - `WithdrawReviewRules.requireSelection(List<Long> ids)` 空列表抛出 `BusinessException("请选择提现记录")`
  - `WithdrawReviewRules.pending(String status)` 仅 `PENDING` 为 true
  - `WithdrawReviewRules.approve(BigDecimal balance, BigDecimal frozen, BigDecimal amount)` 返回余额不变、冻结减少、流水为负数
  - `WithdrawReviewRules.reject(BigDecimal balance, BigDecimal frozen, BigDecimal amount)` 返回余额增加、冻结减少、流水为正数
  - `WithdrawReviewRules.WalletEffect` 字段 `balance`、`frozen`、`flowAmount`
  - `WithdrawBatchRunner.run(List<Long> ids, ItemAction action)` 返回 `Counts`
  - `WithdrawBatchRunner.Outcome` 为 `SUCCESS`、`SKIPPED`
  - `WithdrawBatchRunner.Counts` 字段 `successCount`、`skippedCount`、`failedCount`
  - `WithdrawBatchRunner.ItemAction.apply(Long id)` 返回结果，抛运行时异常则该条记失败

- [x] **Step 1: 写失败测试**

覆盖空选择、去重、同意和拒绝的钱包变化、跳过计数、一条失败不影响后续。

- [x] **Step 2: 运行测试确认失败**

Run: `mvn -pl delta-player test -Dtest=WithdrawReviewRulesTest,WithdrawBatchRunnerTest`
Expected: 编译失败，类不存在。

- [x] **Step 3: 实现规则和计数**

- [x] **Step 4: 运行测试确认通过**

Run: `mvn -pl delta-player test -Dtest=WithdrawReviewRulesTest,WithdrawBatchRunnerTest`
Expected: BUILD SUCCESS

### Task 2: 后台逐条处理与批量接口

**Files:**
- Create: `delta-game/delta-admin/src/main/java/com/delta/admin/service/WithdrawItemService.java`
- Create: `delta-game/delta-admin/src/main/java/com/delta/admin/service/WithdrawBatchService.java`
- Create: `delta-game/delta-admin/src/main/java/com/delta/admin/dto/WithdrawBatchRequest.java`
- Modify: `delta-game/delta-admin/src/main/java/com/delta/admin/controller/AdminWithdrawController.java`

**Interfaces:**
- Consumes: Task 1 的规则和 `WithdrawBatchRunner`
- Produces:
  - `WithdrawItemService.approve(Long id, Long operatorId, String proofImage, String payMethod, LocalDateTime processedAt)`
  - `WithdrawItemService.reject(Long id, Long operatorId, String reason)`
  - 两者返回 `WithdrawBatchRunner.Outcome`，事务传播为 `REQUIRES_NEW`
  - `WithdrawBatchService.approve(List<Long> ids, Long operatorId)`
  - `WithdrawBatchService.reject(List<Long> ids, Long operatorId, String reason)`
  - 两者返回 `WithdrawBatchRunner.Counts`
  - `PUT /admin/withdraw/batch-approve` 请求体 `ids`
  - `PUT /admin/withdraw/batch-reject` 请求体 `ids`、`reason`
  - 单条接口改为调用 `WithdrawItemService`。跳过时仍抛出「提现记录不存在或已处理」

状态更新使用「待审核」条件，更新到 0 行则跳过，不动钱包。通知文案与现在的单条处理一致。

### Task 3: 提现列表

**Files:**
- Modify: `delta-admin-ui/src/api/business.js`
- Modify: `delta-admin-ui/src/views/withdraw/WithdrawList.vue`

- 勾选列只允许待审核。
- 「批量同意」「批量拒绝」放在查询旁边，未勾选时禁用。
- 批量同意确认框展示条数和合计金额。
- 批量拒绝展示条数、合计金额，并允许原因留空。
- 单条同意去掉凭证必填。空的时间和备注按 null 提交。
- 完成后提示成功、跳过、失败条数并刷新列表。
