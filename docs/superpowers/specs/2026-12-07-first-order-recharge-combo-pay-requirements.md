# 需求文档：首单折扣 / 充值满赠 / 商品详情优化 / 组合支付

- 文档日期：2026-12-07
- 适用范围：`delta-game`（后端）、`delta-admin-ui`（后台）、`delta-mp`（小程序 + 客服 H5 支付页）
- 使用方式：按 P1 → P6c 的顺序逐个实现。每个编号都是独立交付单元，有各自的范围、规则和验收标准。依赖关系见 1.2。
- 状态标记：**【待确认】** 表示业务规则尚需拍板，文中已给出默认方案，确认前按默认方案开发。

---

## 1. 总览

### 1.1 需求清单

| 编号 | 需求 | 端 | 难度 | 预估(人天) |
|---|---|---|---|---|
| P1 | 商品详情：规格上移到简介上方 | 小程序 | ★ | 0.5 |
| P2 | 商品列表双列排版 | 小程序 | ★★ | 1（需设计稿） |
| P3 | 商品详情支持富文本 | 后端 + 后台 + 小程序 | ★★ | 2.5 |
| P4 | 客户充值满赠（后台可配置） | 后端 + 后台 + 小程序/H5 | ★★★ | 3.5 |
| P5a | 首单折扣：配置与字段（默认关闭） | 后端 + 后台 | ★★★★ | 1 |
| P5b | 首单折扣：支付判定、返还入账、统计与结算口径 | 后端 | ★★★★ | 2.5 |
| P5c | 首单折扣：退款回收返还金额 | 后端 | ★★★★ | 1 |
| P6a | 余额冻结/解冻服务（原子操作） | 后端 | ★★★★★ | 1 |
| P6b | 组合支付：多支付记录、退款拆分、积分与统计 | 后端 | ★★★★★ | 4.5 |
| P6c | 组合支付：小程序、H5 与回调链路 | 后端 + 小程序/H5 | ★★★★★ | 3 |

合计约 21 人天（含各自测试）。

### 1.2 依赖与执行顺序

```
P1  P2  P3  P4            互相独立，可任意顺序/并行
P5a → P5b → P5c            串行
P6a → P6b → P6c            串行
```

- P5b、P5c、P6b 都会改动 `StatsMapper` 和退款逻辑，**不要并行**。
- P4 与 P5b 都会改 `PaymentServiceImpl`，并行时注意合并冲突。
- P5b 中要把"订单支付完成后的公共处理"抽成一个方法，供 P6c 复用（见 P5b 的实现提示）。

### 1.3 通用约定

- 金额：`BigDecimal`，保留 2 位小数，四舍五入（`HALF_UP`）；数据库 `decimal(10,2)`。
- 数据库迁移：Flyway 脚本放 `delta-game/delta-admin/src/main/resources/db/migration/`，命名 `V2026xxxx__描述.sql`（当前最新为 `V20261126`）；同时在 `docs/migrations/` 留一份同名说明，与现有做法一致。
- 系统配置：写入 `sys_config`，用 `INSERT ... SELECT ... WHERE NOT EXISTS` 保证幂等（参考 `V20260616__trial_order_config.sql`），分组统一用「订单配置」或「充值配置」。
- 资金流水：统一写 `transaction` 表，新增的 `type` 见附录 A。
- 余额变更必须在事务内，并持有用户钱包锁（Redis key：`wallet:{userId}`）。
- 所有后台写操作加 `@OpLog`，与现有 Controller 保持一致。
- 审核模式（`isUnderReview`）下，涉及支付/余额的新入口一律隐藏，保持现有行为。

### 1.4 待确认决策汇总

| 编号 | 问题 | 默认方案 | 影响 |
|---|---|---|---|
| D1 | 规格卡片位置：整块放在商品名之上，还是放在商品名/副标题与简介（`description`）之间 | 放在名称区与简介之间 | P1 |
| D2 | 富文本是新增 `detail` 字段，还是把 `description` 升级为富文本 | 新增 `detail`，`description` 保持纯文本简介 | P3 |
| D3 | 充值满赠：取满足条件的最高一档，还是按倍数累加 | 取最高一档，固定赠送金额 | P4 |
| D4 | 充值赠送是否加积分 | 积分只按本金计算，赠送部分不加 | P4 |
| D5 | 首单折扣计算基数 | 订单实付金额 `order.amount`（已扣除优惠券/会员折扣） | P5 |
| D6 | 首单定义 | 该用户历史上第一笔已支付订单；首单退款后，后续订单不再算首单 | P5 |
| D7 | 体验单是否参与首单折扣 | 不参与，也不占用首单资格 | P5 |
| D8 | 余额支付的首单是否返还 | 返还 | P5 |
| D9 | `payment` 表口径的 GMV 是否改为折后金额 | 保持实收口径；订单统计、收益统计、结算按折后口径 | P5 |
| D10 | 首单订单退款，返还金额如何回收 | 全额退款回收全部返还；部分退款按比例回收；余额不足则扣到 0 并记录差额 | P5c |
| D11 | 组合支付抵扣金额 | 自动抵扣可用余额（不超过订单额减 0.01 元），不支持自定义 | P6 |
| D12 | 组合支付退款顺序 | 先退微信，再退余额 | P6b |
| D13 | 组合支付积分基数 | 按微信实付部分计算，余额部分不加积分 | P6b |

---

## 2. P1 商品详情：规格上移到简介上方

**目标**：用户进入商品详情后，先看到规格选择，再看到简介。

**现状**：`delta-mp/pages/product/detail.vue` 中，`info-card`（商品名、副标题、分类、`description` 简介）在前，规格/数量的 `option-card` 在后。

**需求**：
1. 规格与数量卡片放到简介（`description`）上方。
2. 默认方案（D1）：商品名、副标题、分类标签仍在最上，其后是规格/数量卡片，再后是简介。实现上把 `info-card` 拆成"名称区"和"简介区"两块，中间插入 `option-card`。
3. 其余区域顺序不变：价格卡 → 名称区 → 规格数量 → 简介 → 优惠券 → 商品详情 → 底部操作栏。

**验收**：
- 有规格/无规格/仅数量三种商品，布局都正常，无规格时不出现空白卡片。
- 选择规格、数量、优惠券的行为与改动前一致。
- 商品没有简介时，简介区不显示。

**涉及文件**：`delta-mp/pages/product/detail.vue`

---

## 3. P2 商品列表双列排版

**目标**：商品列表页一行展示两个商品。

**现状**：`delta-mp/pages/product/list.vue` 的 `.product-grid` 为单列（`flex-direction: column`）。`ProductCard.vue` 已有 `dense` 样式，可复用。

**需求**：
1. 列表改为双列，列间距、行间距按设计稿。
2. 卡片使用 `ProductCard` 的 `dense` 变体，封面图高度按设计稿调整（`coverHeight` 属性）。
3. 两列等宽；同一行两个卡片高度对齐（名称两行截断，副标题一行截断）。
4. 搜索栏、排序栏、分页加载（每页 10 条）、空状态保持不变。

**前置条件**：设计稿到位（待出）。

**验收**：
- 奇数个商品时，最后一行左对齐，不拉伸。
- 长商品名、无副标题、无封面图（占位）的卡片显示正常。
- 排序、搜索、下拉加载更多行为不变。

**涉及文件**：`delta-mp/pages/product/list.vue`、`delta-mp/components/ProductCard.vue`

---

## 4. P3 商品详情支持富文本

**目标**：运营可以在后台用富文本编辑商品详情（图文），小程序端正确展示。

**现状**：
- `product` 表和 `Product` 实体没有 `detail` 字段，后台 `ProductForm.vue` 只有 `description` 纯文本框。
- 小程序 `detail.vue` 已有 `<rich-text :nodes="product.detail">`，但后端没有返回该字段。

**需求（默认方案 D2）**：
1. **数据库**：`product` 新增 `detail`（`mediumtext`，可空），说明"商品详情（富文本 HTML）"。`description` 保留，继续作为纯文本简介。
2. **后端**：
   - `Product` 实体新增 `detail` 字段，后台新增/修改商品接口支持保存。
   - 保存前用 jsoup 白名单清洗：允许 `p, br, strong, b, em, i, u, s, span, h1-h4, ul, ol, li, blockquote, img, a, table 相关标签`；允许 `style` 中的 `color, font-size, text-align, font-weight`；`img` 的 `src` 只允许 `https`；去除 `script`、事件属性、`iframe` 等。
   - `AppProductController`（`/app/product/{id}`）返回的商品对象包含 `detail`；商品列表接口不返回 `detail`，避免流量过大。
3. **后台**：`ProductForm.vue` 的"简介"下方新增"商品详情"富文本编辑器。
   - 编辑器推荐 wangEditor v5（Vue3 版）；确认选型后再引入依赖。
   - 图片上传复用现有 `uploadFile`（`@/api/business`），限制类型为图片、大小不超过 5MB。
   - 工具栏：标题、加粗、颜色、对齐、列表、图片、撤销/重做；不开放视频。
4. **小程序**：`detail.vue` 渲染 `detail` 前，对 HTML 中的 `<img` 注入 `style="max-width:100%;height:auto;display:block"`，对 `<table>` 注入宽度限制；`detail` 为空或仅空标签时，不显示"商品详情"区块。
5. **存量商品**：不做数据迁移，`detail` 为空则不显示。

**验收**：
- 后台编辑含文字、颜色、图片的详情并保存，重新打开能正确回显。
- 小程序展示：图片不超出屏幕宽度，文字样式正确。
- 提交含 `<script>`、`onerror` 的内容，保存后被清洗掉。
- 列表接口响应中不含 `detail`。

**涉及文件**：`delta-game/delta-product` 的 `Product` 与 `ProductController`、`delta-user` 的 `AppProductController`、迁移脚本、`delta-admin-ui/src/views/product/ProductForm.vue`、`delta-mp/pages/product/detail.vue`

---

## 5. P4 客户充值满赠

**目标**：后台可配置"充值满 X 元赠送 Y 元"，客户充值到账时自动赠送，赠送金额进入余额。

**现状**：
- 小程序 `wallet/recharge.vue` 已支持预设金额和自定义金额（1～50000 元）；支付走客服 H5（服务号 JSAPI）。
- 后端 `PaymentServiceImpl.createWalletRechargePayment` 创建充值单，回调时 `creditWalletRecharge` 入账并按储值规则赠积分（`PointsService.addPointsByRecharge`）。
- 没有满赠规则。"自定义充值"能力已存在，不用再开发。

**业务规则（默认方案 D3、D4）**：
1. 规则为"满额赠送"：`min_amount`（满多少）、`gift_amount`（送多少，固定金额）。
2. 充值金额命中多档时，只取满足条件的**最高一档**，不累加。
3. 赠送金额在**创建充值单时**按当时规则计算并快照到支付单；之后规则变更不影响已创建的单。
4. 到账金额 = 本金 + 赠送金额，进入同一个余额，无使用限制。
5. 积分仅按本金计算（D4）。
6. 同一个 `min_amount` 在启用状态下只能有一条；`min_amount > 0`，`gift_amount > 0`，且 `gift_amount < min_amount`（防止配置错误）。
7. 无启用规则时，充值行为与现在完全一致。

**数据库**：
- 新表 `recharge_gift_rule`：`id`、`min_amount`、`gift_amount`、`status`（1 启用 0 停用）、`sort_order`、`created_at`、`updated_at`、`deleted`（逻辑删除）。
- `payment` 新增 `gift_amount decimal(10,2) not null default 0`，说明"充值赠送金额快照"。

**后端**：
- 新增规则管理接口（后台）：列表、新增、修改、启停、删除；加 `@OpLog`。
- 新增 C 端接口 `GET /pay/recharge/gift-rules`：返回启用的规则，按 `min_amount` 升序。
- `POST /pay/recharge` 返回值新增 `giftAmount`。
- `creditWalletRecharge` 在现有"状态条件更新保证只入账一次"的同一事务里：
  - 余额增加 `amount + gift_amount`；
  - 写两条流水：`RECHARGE`（本金）和 `RECHARGE_GIFT`（赠送，备注含规则档位）。
- `H5OrderView` 充值场景可选展示赠送金额（若 H5 页要展示"到账金额"）。

**后台页面**：新增"充值赠送规则"页面（侧边菜单挂在系统管理或用户管理下，菜单与角色权限按现有方式配置），表格 + 新增/编辑弹窗 + 启停开关。

**小程序/H5**：
- `recharge.vue`：展示档位标签（如"充 500 送 20"）；金额变化时实时展示"预计赠送 ¥X、到账 ¥Y"；规则从 `GET /pay/recharge/gift-rules` 读取，不写死。
- 现有积分预览逻辑保持不变。

**验收**：
- 配置 100 送 5、500 送 30，充 99 → 不赠；充 100 → 送 5；充 600 → 送 30（不是 35）。
- 回调重复到达，只入账一次、赠送一次。
- 余额流水能看到两条记录；积分只按本金。
- 规则改动后，已创建未支付的充值单仍按创建时的赠送金额入账。
- 无规则时，充值流程和现在完全一致。

**涉及文件**：`PaymentServiceImpl`、`PayController`、`Payment` 实体、新规则实体/Mapper/Service/Controller、迁移脚本、`delta-admin-ui` 新页面与路由、`delta-mp/pages/wallet/recharge.vue`、`delta-mp/api/pay.js`

---

## 6. P5 首单折扣

**目标**：用户首单支付金额不变，但系统统计和打手结算按折后金额计算；折扣金额自动充值到该用户余额。默认折扣 5%，可配置。

**示例**：首单实付 100 元，折扣率 5%。
- 用户微信/余额实际支付 100 元；
- 订单折后金额（统计、抽佣、打手结算的基数）= 95 元；
- 返还 5 元自动进入用户余额。

### 6.1 P5a 配置与字段（默认关闭）

**目标**：先建好数据结构和开关，不改变任何现有行为。

**系统配置**（`sys_config`，分组「订单配置」）：

| key | 名称 | 类型 | 默认值 |
|---|---|---|---|
| `order.first_order_rebate_enabled` | 首单折扣开关 | boolean | `false` |
| `order.first_order_rebate_rate` | 首单折扣率（0~1） | number | `0.05` |

**数据库**（`order` 表新增）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `is_first_order` | tinyint not null default 0 | 是否首单（支付成功时置位） |
| `first_order_rebate_rate` | decimal(5,4) null | 折扣率快照 |
| `first_order_rebate_amount` | decimal(10,2) not null default 0 | 返还金额 |
| `first_order_rebate_clawed_amount` | decimal(10,2) not null default 0 | 已回收金额（P5c 使用） |
| `effective_amount` | decimal(10,2) null | 折后金额；为空表示非首单，统计/结算口径回退到 `amount` |

**后端**：`Order` 实体同步新增字段；后台订单详情返回这些字段。

**校验**：折扣率范围 0～0.5，超出则拒绝保存（在配置保存校验里加）。

**验收**：迁移脚本可重复执行；开关关闭时，所有现有流程结果与改动前一致。

### 6.2 P5b 支付判定、返还入账、统计与结算口径

**首单判定（默认方案 D6、D7、D8）**：
1. 在**订单支付成功**的事务内判定，不在下单时判定（避免多个未支付订单同时被标为首单）。
2. 判定条件：开关开启；该订单不是体验单；该用户没有其他订单曾经支付成功（含已退款），且没有其他 `is_first_order = 1` 的订单。
3. 加用户钱包锁后判定；用条件更新保证幂等：`UPDATE order SET is_first_order = 1 WHERE id = ? AND is_first_order = 0`。回调重复到达不会重复返还。
4. 余额支付和微信支付两条路径都要触发。

**计算与入账（D5）**：
- `rebate = order.amount × rate`，保留 2 位小数；`rebate = 0` 时不处理。
- `effective_amount = order.amount − rebate`。
- 写入 `is_first_order`、`first_order_rebate_rate`、`first_order_rebate_amount`、`effective_amount`。
- 用户余额增加 `rebate`，写流水 `FIRST_ORDER_REBATE`，备注"首单返还，订单号 xxx"，关联 `related_order_id`。

**口径切换**：以下位置统一把 `order.amount` 改为 `COALESCE(effective_amount, amount)`：

| 位置 | 说明 |
|---|---|
| `SettlementEventListener` | 抽佣、打手/队友分成、线下打手服务费的基数 |
| 转介绍费计算 | 与结算共用 `orderAmount` |
| `UserPointsOrderListener` / `PointsService.addPointsByOrder` | 订单积分基数 |
| `StatsMapper` | `sumOrderAmountByDate`、`sumTotalOrderAmount`、`orderTrend7Days*`、`incomeDaily*`（四条，含 `commissionIncome`）、`userSpendingRank`、`sumOrderAmountByDateRange` |
| 打手端订单/收益展示 | `PlayerOrderController`、`PlayerIncomeServiceImpl` 中展示订单金额的位置，需逐个确认 |
| 通知文案 | `AdminOrderNotifyListener`、`NotificationEventListener` 中用到订单金额的位置，按"用户实付"还是"折后"逐个确认 |

- `payment` 表口径的 GMV（`sumPaidGross*`、`paidGrossTrend7Days` 等）**保持实收口径不变**（D9），不改。

**实现提示**：
- 在 `PaymentServiceImpl` 里抽出公共方法（如 `completeOrderPayment(order)`），包含"订单置为 PAID、记进度、销量+1、核销优惠券、删超时 key、发事件、自动指派"以及首单判定。`doBalancePay` 和微信回调两处都调用它，P6c 也会复用。
- `doBalancePay` 外层 `createBalancePayment` 已持有 `wallet:{userId}` 锁，首单返还入账时要复用该锁，不能再次加锁（会失败）；微信回调路径需要自己加锁。

**前端展示（可选，不影响主流程）**：
- 订单详情页、后台订单详情显示"首单返还 ¥X"。
- 支付页可提示"首单支付成功后返还 ¥X 至余额"（需要预估接口时另议）。

**验收**：
- 开关关闭：行为不变。
- 开关开启：用户首单 100 元，余额 +5，订单 `effective_amount = 95`；订单确认后，打手结算、抽佣、收益日报、积分均按 95 元计算。
- 同一用户同时创建两个未支付订单，先支付的成为首单，后支付的不是。
- 回调重复到达，只返还一次。
- 体验单不返还，也不占用首单资格。
- 非首单订单所有口径与改动前一致。

### 6.3 P5c 退款回收返还金额

**规则（默认方案 D10）**：
- 对 `is_first_order = 1` 的订单退款时，回收已返还的余额：
  - 全额退款：回收全部 `first_order_rebate_amount`；
  - 部分退款：回收 `rebate × 退款金额 / order.amount`，累计不超过未回收金额（累计值记录在 `first_order_rebate_clawed_amount`）。
- 回收时若用户余额不足：扣到 0，差额写入流水备注，不让退款失败。
- 回收写流水 `FIRST_ORDER_REBATE_CLAWBACK`。
- 覆盖所有退款入口：`refundByOrderId`（两个重载）、`refund(paymentId, ...)`（仲裁退款）、用户取消退款、后台强制退款。建议在 `processRefund` 之后统一调用一个回收方法。

**验收**：
- 首单全额退款：余额扣回 5 元；订单 `first_order_rebate_clawed_amount = 5`。
- 首单退一半：回收 2.5 元。
- 余额只剩 2 元时全额退款：扣到 0，差额在备注中记录，退款流程成功。
- 退款接口重复调用不重复回收。

**涉及文件（P5 整体）**：`PaymentServiceImpl`、`SettlementEventListener`、`PointsService`、`StatsMapper`、`Order` 实体、后台订单页、迁移脚本

---

## 7. P6 组合支付（微信 + 余额）

**目标**：C 端支付订单时，余额不足以全额支付的用户，可以用余额抵扣一部分，其余用微信支付。

**现状**：
- 微信支付走"小程序 → 企微客服 → 客服 H5（服务号 JSAPI）"，`PayController.issueKfPayToken` 签发 payToken，`H5PayController` 提供查单与预下单。
- 余额支付走 `createBalancePayment` / `doBalancePay`，一单一条 `payment`。
- 退款、`selectOrderPayMethod`、GMV 统计都假设一个订单只有一条已支付记录。
- 钱包余额更新是读后写（`getByUserId` → `setBalance` → `updateById`），仅靠 Redis 锁防并发。

### 7.1 业务规则

1. 仅在选择"微信支付"时出现"使用余额抵扣"选项；纯余额支付、纯微信支付保持现有流程。
2. 抵扣金额（D11）：`a = min(可用余额, 订单金额 − 0.01)`，其中 `可用余额 = balance − frozen_amount`；`b = 订单金额 − a` 为微信支付金额，且 `b ≥ 0.01`。用户不能自定义抵扣金额。
3. 可用余额 ≥ 订单金额时，引导用户使用现有"余额支付"；可用余额为 0 时不显示抵扣选项。
4. 抵扣金额始终由服务端在预下单时计算，不信任客户端传值。
5. 订单创建后的价格口径不变；首单折扣（P5）在订单整体支付完成后判定，基数仍是 `order.amount`。

### 7.2 P6a 余额冻结/解冻服务

**目标**：提供原子的余额操作，不改变任何现有行为，可独立测试。

- 在 `WalletService` 增加方法，全部用单条 SQL 保证原子（返回影响行数，0 表示失败）：
  - `freeze(userId, amount)`：`balance − frozen_amount ≥ amount` 时 `frozen_amount += amount`；
  - `unfreeze(userId, amount)`：`frozen_amount ≥ amount` 时 `frozen_amount −= amount`；
  - `deductFrozen(userId, amount)`：`frozen_amount ≥ amount` 时同时 `balance −= amount`、`frozen_amount −= amount`；
  - `deductAvailable(userId, amount)`：`balance − frozen_amount ≥ amount` 时 `balance −= amount`；
  - `credit(userId, amount)`：`balance += amount`。
- 现有读后写位置改为调用这些方法：`doBalancePay`、`creditWalletRecharge`、`processRefund` 的余额分支；`AdminUserController.adjustBalance` 可选改造。
- 保留现有 Redis 钱包锁。
- 补充单元测试，覆盖余额不足、冻结超额、并发扣减。

**验收**：现有余额支付、充值、退款回归结果不变；单元测试通过。

### 7.3 P6b 支付模型、退款、积分与统计

**支付记录模型**：一个组合订单对应两条 `payment`，共用 `order_id`：

| 记录 | `pay_method` | `amount` | 状态流转 |
|---|---|---|---|
| 余额部分 | `BALANCE` | a | `PAYING`（已冻结）→ `PAID`（扣除冻结）；或 `FAILED`（释放冻结） |
| 微信部分 | `WECHAT` | b | `PAYING` → `PAID` |

- 约束：订单所有 `payment` 都为 `PAID` 才视为订单已支付；任意一条 `FAILED`，订单仍可重新发起支付。
- 现有 `createWxPayment` 中"已有 PAYING 记录则直接复用"的逻辑要改：若已有 PAYING 的微信单金额与本次重新计算的 b 不一致，需先把旧单置 `FAILED`（并释放旧的冻结），再创建新单（微信不允许同一 `out_trade_no` 改金额）。
- 微信回调（订单分支）需要新增金额校验：回调金额必须等于该微信 `payment.amount`（目前仅充值分支校验）。

**释放冻结的时机**：
- 订单取消（用户取消、超时自动取消 `OrderPayTimeoutListener`）；
- 重新计算抵扣金额；
- 新增补偿定时任务：扫描状态为 `PAYING` 的 `BALANCE` 记录，若其订单已不是待支付状态或已过支付截止时间，释放冻结并置 `FAILED`。

**退款（D12）**：
- 保持对外签名不变：`refundByOrderId(orderId, amount, reason)`、`refund(paymentId, ...)`。
- 改为按订单整体处理：取订单所有 `PAID` 的 `payment`，退款总额 R 按"先微信、后余额"分配：`微信退款 = min(R, 微信支付额)`，`余额退款 = R − 微信退款`。
- 微信部分走微信退款接口（`total` 用微信那条的 `amount`，不能用订单总额）；余额部分走 `credit` 并写 `REFUND` 流水。
- 两条记录分别记录 `refund_amount`、`refund_time`，状态置 `REFUNDED`。
- 仲裁退款（`CsComplaintController` 调用 `paymentService.refund(payment.getId(), ...)` 的两处）改为按订单退款。
- 与 P5c 联动：退款完成后统一执行首单返还回收。

**积分（D13）**：
- 现有规则：余额支付订单不加积分（`selectOrderPayMethod` 判断）。
- 改为：新增查询订单微信已支付金额，积分基数 = `COALESCE(effective_amount, amount) × 微信支付额 / amount`；纯微信支付与现状一致，纯余额支付仍不加积分。

**统计**：
- `payment` 口径 GMV 汇总 `amount`，组合订单两条记录相加等于订单总额；`countPaidOrders` 使用 `COUNT(DISTINCT order_id)`，不会重复计数。
- 退款类统计按记录汇总 `refund_amount`，加总后等于订单退款额，无需改口径，但需回归验证。

**后台展示**：订单详情的支付信息显示"微信 ¥b + 余额 ¥a"。

**验收**：
- 组合支付成功后：订单为 `PAID`，余额扣 a，微信收 b，两条 `payment` 均为 `PAID`，两条对应流水。
- 订单超时未付：冻结释放，余额恢复可用。
- 全额退款：微信退 b、余额退 a；部分退款按"先微信后余额"分配。
- 余额并发消耗：冻结后其他订单的余额支付不能使用被冻结的部分。
- 纯余额、纯微信支付的现有用例全部回归通过。

### 7.4 P6c 小程序、H5 与回调链路

**接口与载荷**：
- `GET /pay/kf/token/{orderId}` 新增参数 `useBalance`（默认 false）；`PayTokenPayload` 与 `PayTokenServiceImpl` 增加该标记并纳入签名；旧 token 没有该标记时一律按纯微信处理（兼容已发出的链接）。
- `GET /pay/h5/order`：`H5OrderView` 增加 `balanceDeductAmount`、`wechatPayAmount`（预估值）；未启用时 `balanceDeductAmount = 0`。
- `POST /pay/h5/prepay`：服务端在钱包锁内重新计算 a、b，冻结 a，创建/复用支付单后向服务号发起 JSAPI（金额为 b）。预估值与实际值不一致时，以实际值为准并返回给 H5 展示。
- 微信回调：校验金额后，在同一事务内完成微信记录置 `PAID`、余额记录 `deductFrozen` 并置 `PAID`、写 `CONSUMPTION` 流水、调用 P5b 的 `completeOrderPayment`（订单置 `PAID` 等）。回调重复到达保持幂等。
- 现有 `PayController.wxPay`（小程序原生 JSAPI，`/pay/wx/{orderId}`）前端未使用，**不支持组合支付**，保持不变。

**小程序 `pay.vue`**：
- 选择"联系客服支付"（微信）时，下方出现"使用余额抵扣"开关，展示"可抵扣 ¥a，还需微信支付 ¥b"；默认关闭。
- 开关开启时，`getPayKfToken` 传 `useBalance=true`；其余流程不变。
- 余额为 0 或审核模式下不显示该开关。

**H5 `h5pay.vue`**：
- 支付金额区展示"订单金额 / 余额抵扣 / 微信支付"三行；预下单返回的实际金额与展示不一致时，更新展示并提示。
- 余额已被他处占用导致无法抵扣时，提示后按新的金额继续，或让用户返回小程序重新发起。
- 支付成功/失败/已支付的提示逻辑沿用现有处理（含错误码 4010）。

**验收**：
- 小程序开启余额抵扣 → 打开客服 → H5 展示余额抵扣与微信金额 → 完成支付 → 订单变为已支付，余额与流水正确。
- 中途关闭 H5 或支付失败：余额冻结在订单超时时释放；用户重新进入可再次支付。
- 开关关闭：行为与改动前完全一致。
- 旧版 H5 链接（无标记）仍按纯微信支付。
- 用测试账号在真实环境至少各走一遍：组合支付成功、放弃支付、超时取消、全额退款、部分退款。

**涉及文件（P6 整体）**：`WalletService(Impl)`、`PaymentServiceImpl`、`PayController`、`H5PayController`、`PayTokenPayload`、`PayTokenServiceImpl`、`H5OrderView`、`CrossModuleMapper`、`CsComplaintController`、`OrderPayTimeoutListener`、新增补偿定时任务、`delta-mp/pages/order/pay.vue`、`delta-mp/pages/order/h5pay.vue`、`delta-mp/api/pay.js`

---

## 附录 A 新增资金流水类型

| `transaction.type` | 含义 | 所属需求 |
|---|---|---|
| `RECHARGE_GIFT` | 充值赠送 | P4 |
| `FIRST_ORDER_REBATE` | 首单返还 | P5b |
| `FIRST_ORDER_REBATE_CLAWBACK` | 首单返还回收 | P5c |

组合支付复用现有 `CONSUMPTION`（扣款）和 `REFUND`（退款）。后台流水列表中如有类型枚举/中文映射，需同步补充。

## 附录 B 新增配置项

| key | 默认值 | 所属需求 |
|---|---|---|
| `order.first_order_rebate_enabled` | `false` | P5a |
| `order.first_order_rebate_rate` | `0.05` | P5a |

## 附录 C 数据库变更汇总

| 表 | 变更 | 所属需求 |
|---|---|---|
| `product` | 新增 `detail mediumtext` | P3 |
| `recharge_gift_rule` | 新建 | P4 |
| `payment` | 新增 `gift_amount decimal(10,2) default 0` | P4 |
| `order` | 新增 `is_first_order`、`first_order_rebate_rate`、`first_order_rebate_amount`、`first_order_rebate_clawed_amount`、`effective_amount` | P5a |
| `sys_config` | 新增 2 条配置 | P5a |
| `payment` / `wallet` | 无结构变更（组合支付使用现有字段，新增的是状态使用方式） | P6 |
