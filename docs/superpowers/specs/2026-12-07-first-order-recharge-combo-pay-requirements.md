# 需求文档：首单折扣 / 充值满赠 / 商品详情优化 / 组合支付

- 文档版本：v2（2026-12-11，已逐条对照代码核实）
- 适用范围：`delta-game`（后端）、`delta-admin-ui`（后台）、`delta-mp`（小程序 + 客服 H5 支付页）
- 状态标记：**【待确认】** 表示业务规则尚需拍板，文中已给出默认方案，确认前按默认方案开发。

---

## 0. 给执行者的说明（必读）

1. **一次只做一个任务**（如 P3、P5b）。动手前先读完本文第 2 章「通用约定」和该任务的完整章节，再读"涉及文件"里列出的源码。
2. **不做范围外的事**：每个任务都有"不在范围"小节；发现其他问题，写进交付说明，不顺手修改。
3. **以代码为准**：本文描述与代码冲突时，先停下来向需求方确认，不要自行猜测。
4. **依赖任务**：标了前置依赖的任务，开工前先确认前置任务已合入（看第 1 章总览表的"状态"列）。
5. **交付物**：代码 + SQL 脚本（如有）+ 单元测试（后端规则类必须有）+ 一段交付说明，内容包括：改了哪些文件、怎么验证的、哪些需要人工在测试环境验证。完成后把总览表里该任务的状态改成"已完成"。
6. **不要自行提交或推送代码**，除非需求方要求。

---

## 1. 总览

### 1.1 任务清单

| 编号 | 任务 | 端 | 难度 | 预估(人天) | 前置依赖 | 状态 |
|---|---|---|---|---|---|---|
| P1 | 商品详情：规格上移到简介上方 | 小程序 | ★ | 0.5 | 无 | 已完成 |
| P2 | 商品列表双列排版 | 小程序 | ★★ | 1 | 无 | 未开始 |
| P3 | 商品详情支持富文本 | 后端 + 后台 + 小程序 | ★★ | 1.5 | 无 | 已完成 |
| P4 | 客户充值满赠（后台可配置） | 后端 + 后台 + 小程序 | ★★★ | 3.5 | 无 | 已完成 |
| P5a | 首单折扣：配置、字段、规则类（默认关闭） | 后端 | ★★★ | 1 | 无 | 已完成 |
| P5b | 首单折扣：支付判定、返还入账、口径切换 | 后端 + 小程序 + 后台 | ★★★★ | 3 | P5a | 已完成 |
| P5c | 首单折扣：退款回收返还金额 | 后端 | ★★★★ | 1 | P5b | 已完成 |
| P6a | 余额原子操作（无行为变化） | 后端 | ★★★ | 1 | 无 | 已完成 |
| P6b | 组合支付：后端服务层（冻结、回调、退款、积分、补偿任务） | 后端 | ★★★★★ | 4.5 | P6a | 已完成 |
| P6c | 组合支付：接口、payToken、小程序与 H5 页面 | 后端 + 小程序/H5 | ★★★★★ | 3 | P6b | 已完成 |

### 1.2 依赖与冲突

```
P1  P2  P3  P4              互相独立
P5a → P5b → P5c              串行
P6a → P6b → P6c              串行
```

- **共用文件冲突**：P4、P5b、P5c、P6a、P6b 都会改 `PaymentServiceImpl`，**不要并行**开发，按编号顺序合入。后做的任务以合入后的最新代码为准，调整本文给出的插入位置。
- P5b 抽出的 `completeOrderPayment` 方法会被 P6b 复用；若 P6b 先于 P5b 开发，由 P6b 负责抽出该方法（规格见 6.2 第 2 步）。
- P6b/P6c 与 P5 同时存在时，首单返还在"订单整体支付完成"时触发一次（即 `completeOrderPayment` 内）。

---

## 2. 通用约定（已核实）

### 2.1 环境与验证

- 后端：Java 17、Spring Boot 3.2、MyBatis-Plus 3.5.5、Maven 多模块（`delta-game/pom.xml`）。
  - 编译：`cd delta-game && mvn clean package -DskipTests -pl delta-admin -am`
  - 单测：`cd delta-game && mvn -pl <模块> -am test -Dtest=<测试类名> -Dsurefire.failIfNoSpecifiedTests=false`
  - 测试框架：JUnit5 + Mockito（`@ExtendWith(MockitoExtension.class)`，参考 `delta-pay/src/test/.../PayTokenServiceImplTest.java`）。**没有数据库集成测试**，SQL 正确性需在测试库手工验证。
  - **注意：当前开发机未安装 JDK**（`java -version` 报 "Unable to locate a Java Runtime"）。需要先安装 JDK 17，否则无法编译和运行单测；无法安装时在交付说明里写明"未编译验证"。
- 后台：`cd delta-admin-ui && npm run build`（Vite + Vue3 + Element Plus），无单测/lint。
- 小程序：`cd delta-mp && npm run build:mp-weixin`；H5 支付页：`npm run build:h5`（uni-app，H5 路由 `hash`，base `/h5/`）。无单测，需在微信开发者工具中人工验证。
- 测试环境：`test.guokegames.online`，后端 profile `test`（见 `docs/各端打包命令.md`、`docs/测试环境搭建-guokegames.md`）。**真实微信支付/退款只能由人在测试环境验证**，执行者负责列出测试用例。

### 2.2 模块与包位置

| 模块 | 内容 | 依赖 |
|---|---|---|
| `delta-common` | 公共 Mapper（`StatsMapper`、`CrossModuleMapper`、`ScheduledTaskMapper`）、定时任务、`SecurityConfig`、`@OpLog` | 最底层，**不能依赖业务模块** |
| `delta-product` | 商品、规格、体验单（`TrialOrderService.isTrialProduct`） | common |
| `delta-order` | 订单 `Order`、`OrderService` | common、product 等 |
| `delta-user` | 用户、钱包 `Wallet`/`WalletService`、积分 `PointsService` | common、order 等 |
| `delta-pay` | 支付 `Payment`/`PaymentServiceImpl`、流水 `TransactionService`、payToken、H5 支付 | common、order、user |
| `delta-admin` | 后台 Controller、结算监听 `SettlementEventListener`、启动模块 | 全部 |

新类放置：支付/充值/首单相关的实体、Mapper、Service 放 `delta-pay`（`com.delta.pay.entity|mapper|service|service.impl`）；后台管理接口放 `delta-admin`（`com.delta.admin.controller`）。

### 2.3 数据库脚本

- **项目没有接入 Flyway**。脚本统一放在 `delta-game/delta-admin/src/main/resources/db/migration/`，命名 `V<yyyyMMdd>__<描述>.sql`（目前最新为 `V20261207__product_detail_rich_text.sql`），由人工在测试库、正式库执行。
- 脚本必须可重复执行，或在文件头注释写明"只执行一次"。新增 `sys_config` 用 `INSERT ... SELECT ... WHERE NOT EXISTS`，参考 `V20260616__trial_order_config.sql`。
- 不需要同步修改根目录的 `delta_game.sql` 全量库结构文件，也不需要在 `docs/migrations/` 留副本。
- 订单表名是 MySQL 保留字，手写 SQL 必须写成 `` `order` ``。

### 2.4 配置读取

- `sysConfigService.getConfigValue(key, defaultValue)` 返回 `String`；布尔配置存 `"true"`/`"false"`。
- 后台"系统配置"页（`delta-admin-ui/src/views/system/SysConfig.vue`）按 `config_group` 分 Tab，只显示有 `config_name` 的项，`value_type` 支持 `text/number/select/boolean/textarea/image`。
- **配置保存接口没有校验钩子**（`SysConfigController.batchUpdate` 直接保存），数值合法性在**读取时**校验：非法值按"功能关闭"处理，并打 `warn` 日志。

### 2.5 金额、钱包、流水

- 金额统一 `BigDecimal`，保留 2 位小数，`RoundingMode.HALF_UP`；数据库 `decimal(10,2)`。
- 用户钱包：`wallet` 表（`balance` 余额、`frozen_amount` 冻结），实体 `com.delta.user.entity.Wallet`，`WalletService.getByUserId / initWallet`。可用余额 = `balance − frozen_amount`。
- 钱包锁：Redis `wallet:{userId}`，用法 `redisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofSeconds(10))`，`finally` 里删除。**同一线程里已经持有锁时，不能再次加锁**（会直接失败）。
- 资金流水：`transactionService.record(type, userType, userId, amount, balanceBefore, balanceAfter, relatedOrderId, relatedPaymentId, relatedWithdrawId, remark)`，用户的 `userType = "USER"`；扣款时 `amount` 为负数。
- 小程序钱包页流水类型中文映射在 `delta-mp/pages/wallet/index.vue` 的 `TX_TYPE_MAP`。新增类型必须补上；现有的 `CONSUMPTION` 也缺映射，补为"订单支付"。

### 2.6 已知的现有问题（相关任务必须处理）

1. **余额支付事务失效**：`PaymentServiceImpl.createBalancePayment`（没有 `@Transactional`）内部通过 `this.doBalancePay(...)` 调用；`doBalancePay` 上的 `@Transactional` 因为同类自调用而**不生效**。现在扣余额、写支付单、改订单不在同一个事务里。由 **P5b** 修复；若 P6a 先做，则由 **P6a** 修复。修复方式：注入 `TransactionTemplate`，在 `createBalancePayment` 持锁后用 `transactionTemplate.execute(...)` 包住原 `doBalancePay` 逻辑，并去掉 `doBalancePay` 上的 `@Transactional`。
2. **余额读后写**：`doBalancePay`、`creditWalletRecharge`、`processRefund` 都是 `getByUserId → setBalance → updateById`，只靠 Redis 锁防并发。由 **P6a** 改为原子 SQL。
3. **订单微信回调不校验金额**：`handleWxPayV3Notify` 只有充值分支校验了回调金额。由 **P6b** 补齐订单分支的校验。
4. **订单关闭后才到达的微信回调**：订单已取消时回调到达，现在支付单会被置为 `PAID`，但订单不变、也不退款。由 **P6b** 处理（见 6.3）。

### 2.7 后台权限与接口约定

- 后端 `SecurityConfig`：`/admin/**` 仅 `ADMIN` 角色可访问，`/cs/**` 允许 `ADMIN`、`CS`。后台"运营/店长"账号的接口令牌也是 `ADMIN`（见 `delta-admin-ui/src/utils/role.js` 注释）。
- 后台菜单在 `delta-admin-ui/src/router/index.js` 中通过 `meta.roles`（`admin/cs/operator/manager`）控制显示。
- 后台写接口加 `@OpLog(module = "...", operation = "...")`（`com.delta.common.annotation.OpLog`）。
- 后台 API 封装放在 `delta-admin-ui/src/api/*.js`，使用 `request({ url, method, params|data })`。
- 统一返回 `R.ok(data)` / `R.fail(msg)`；业务异常抛 `BusinessException(msg)` 或 `BusinessException(code, msg)`。

### 2.8 审核模式

小程序 `useAuditMode().isUnderReview` 为真时，涉及支付、余额的新入口一律隐藏，与现有页面做法一致（如 `pay.vue` 里余额支付在审核模式下隐藏）。

### 2.9 资金可追溯规范（全功能通用）

- **所有涉及用户余额变动的业务**（充值、充值赠送、订单支付、退款、管理员调账、首单返还、首单返还回收、组合支付余额冻结/解冻/扣款/退款等），都必须写入 `transaction` 表（`user_type = 'USER'`），并正确关联 `related_order_id` 或 `related_payment_id`、记录变动前后余额与中文备注。
- 管理后台「用户管理 → 资金流水」（`/user/transactions`，接口 `GET /admin/user/transactions`）提供全量资金流水查询与追溯；后续 P5、P6 新增流水类型时，需同步维护 `UserTransactionList.vue` 中的 `TYPE_META` 映射，确保后台可直接按类型筛选与查看。

---

## 3. 待确认决策

| 编号 | 问题 | 默认方案 | 影响 |
|---|---|---|---|
| D1 | 规格卡片位置 | 放在"商品名/副标题/分类"与"简介 `description`"之间 | P1 |
| D2 | 富文本字段 | 新增 `detail`（已建），`description` 保持纯文本简介 | P3 |
| D3 | 充值满赠叠加方式 | 只取满足条件的最高一档，赠送固定金额 | P4 |
| D4 | 充值赠送是否加积分 | 积分只按本金计算 | P4 |
| D5 | 首单折扣计算基数 | 订单实付 `order.amount`（已扣优惠券/会员折扣，可与二者叠加） | P5 |
| D6 | 首单定义 | 该用户第一笔支付成功的非体验单订单；首单退款后，后续订单不再算首单 | P5 |
| D7 | 体验单 | 不参与首单折扣，也不占用首单资格 | P5 |
| D8 | 余额支付的首单 | 照常返还 | P5 |
| D9 | `payment` 口径 GMV | 保持实收口径不变；订单统计、收益统计、结算、积分按折后口径 | P5 |
| D10 | 首单退款回收 | 全额退款回收全部返还；部分退款按比例回收；可用余额不足以扣回本次应回收金额时，整笔退款拒绝，不调用微信退款 | P5c |
| D11 | 组合支付抵扣额 | 自动抵扣可用余额，最多到"订单额 − 0.01 元"，不支持自定义 | P6 |
| D12 | 组合支付退款顺序 | 先退微信，再退余额 | P6b |
| D13 | 组合支付积分基数 | 按微信实付占比计算，余额部分不加积分（与"余额支付不加积分"一致） | P6b |
| D14 | 订单已关闭后才到达的微信回调 | 不改订单，自动把该笔微信款原路退回，打 `error` 日志 | P6b |
| D15 | 充值赠送规则菜单可见角色 | 仅 `admin` | P4 |

---

## 4. P1 商品详情：规格上移到简介上方

**目标**：进入商品详情后，先看到规格选择，再看到简介。

**现状**：`delta-mp/pages/product/detail.vue` 的顺序是：轮播 → `price-card` → `info-card`（`product-name`、`product-subtitle`、`meta-row` 分类标签、`desc-wrap` 简介）→ `option-card`（规格/数量）→ `coupon-section` → `detail-section` → `bottom-bar`。

**实施步骤**：
1. 把 `info-card` 里的 `desc-wrap` 拆出来，放进一个新的简介卡片（如 `desc-card`，样式沿用 `info-card` 的外边距、内边距、圆角、背景色）。
2. 新顺序：轮播 → 价格卡 → 名称卡（商品名、副标题、分类）→ `option-card` → 简介卡 → 优惠券 → 商品详情 → 底部栏。
3. 简介卡保留原来的 `v-if="product.description"`；名称卡里不再需要 `desc-divider`。

**不在范围**：规格选择逻辑、价格计算、样式改版。

**验收**：
- 有规格、无规格只有数量、两者都没有这三种商品，布局都正常；`option-card` 不显示时没有空白卡片。
- 选择规格、数量、优惠券，以及"立即购买"跳转参数，与改动前一致。
- 没有简介的商品不显示简介卡。

**涉及文件**：`delta-mp/pages/product/detail.vue`

---

## 5. P2 商品列表双列排版

**目标**：商品列表页一行展示两个商品。

**现状**：`delta-mp/pages/product/list.vue` 的 `.product-grid` 是单列（`flex-direction: column; row-gap: 20rpx`）。首页推荐区已经是双列：`delta-mp/pages/index/index.vue` 中 `.product-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 20rpx; }`，卡片用默认 `<ProductCard :product="p" />`。

**实施步骤**：
1. 有设计稿按设计稿实现；**没有设计稿时**，与首页推荐区保持一致：复制上面的 grid 样式，卡片用默认属性（不加 `dense`，`coverHeight` 用默认 340）。
2. 名称两行截断、副标题一行截断（`ProductCard` 已实现，确认在双列宽度下生效）。
3. 搜索栏、排序栏、分页（每页 10 条）、空状态、"加载中"提示保持不变；"加载中"和空状态要占满整行，不要落进 grid 的单个格子。

**不在范围**：修改 `ProductCard` 在其他页面的表现。如需修改卡片样式，只能新增属性，默认值保持现状。

**验收**：
- 奇数个商品时，最后一个靠左、不拉伸。
- 长名称、无副标题的卡片显示正常，同一行两张卡片的封面图高度一致。
- 排序、搜索、上拉加载更多与改动前一致；首页推荐区显示不受影响。

**涉及文件**：`delta-mp/pages/product/list.vue`（必要时 `delta-mp/components/ProductCard.vue`）

---

## 6. P3 商品详情支持富文本

**目标**：运营在后台用富文本编辑商品详情（图文），小程序正确展示。

### 6.1 当前进度（已合入）

- 脚本 `V20261207__product_detail_rich_text.sql`：`product` 新增 `detail mediumtext`（**需确认测试库、正式库是否已执行**）。
- `Product` 实体已有 `private String detail;`。
- `delta-product` 已引入 jsoup，已有 `com.delta.product.service.RichTextSanitizer`（`sanitize(html)`：null 原样返回表示不修改，空白或只有空标签返回 `""`）及单测 `RichTextSanitizerTest`。
- 小程序 `detail.vue` 已有 `<rich-text :nodes="product.detail" />` 区块。

### 6.2 剩余工作

1. **后端：保存时清洗**。在 `ProductServiceImpl.normalizeProduct(...)` 中加 `product.setDetail(RichTextSanitizer.sanitize(product.getDetail()));`（`save`/`updateById`/`saveOrUpdate` 都会经过这里）。
2. **后端：列表不返回详情**。在 `Product.detail` 上加 `@TableField(select = false)`，所有列表查询（`/product/list`、`/product/recommend`、`/app/product/list`、首页、客服端）自动不查该列。
3. **后端：详情接口补查**。`ProductMapper` 新增 `@Select("SELECT detail FROM product WHERE id = #{id}") String selectDetail(@Param("id") Long id);`；`ProductService` 新增 `fillDetail(Product)`；以下两个接口在 `fillVariants` 旁边调用它：
   - `ProductController.detail`（`GET /product/{id}`，后台编辑页回显 + 小程序兜底接口）
   - `AppProductController.detail`（`GET /app/product/{id}`，小程序详情主接口）
4. **后台：富文本编辑器**。
   - 依赖：`npm i @wangeditor/editor @wangeditor/editor-for-vue@next`（wangEditor v5 的 Vue3 版）。
   - 新建 `delta-admin-ui/src/components/RichTextEditor.vue`，支持 `v-model`，组件卸载时销毁编辑器实例。
   - 工具栏：标题、加粗、斜体、下划线、颜色、对齐、有序/无序列表、引用、插入图片、撤销/重做；去掉视频、代码块、表情、全屏。
   - 图片上传：`MENU_CONF.uploadImage.customUpload` 调用 `uploadFile(file)`（`@/api/business`，接口 `/common/file/upload`，返回的 `res.data` 就是图片 URL），校验规则与 `components/ImageUpload.vue` 一致（必须是图片、小于 5MB）。
   - `ProductForm.vue`：在"简介"（`form.description`）下方新增"商品详情"表单项；`form` 初始值加 `detail: ''`；编辑回显 `detail: p.detail || ''`；提交时带上 `detail`。把简介输入框的占位文字改为"简短介绍（纯文本）"。
5. **小程序：展示适配**。
   - 新建 `delta-mp/utils/richText.js`，导出 `formatRichText(html)`：给 `<img` 注入 `style="max-width:100%;height:auto;display:block;"`（已有 `style` 时追加）；给 `<table` 注入 `style="max-width:100%;"`；输入为空返回 `''`。
   - `detail.vue` 用 `computed` 生成 `detailHtml`，区块改为 `v-if="detailHtml"`，`:nodes="detailHtml"`。

**不在范围**：存量商品数据迁移；视频；把 `description` 改成富文本。

**验收**：
- 后台编辑包含文字、颜色、对齐、图片的详情，保存后重新打开能正确回显。
- 提交包含 `<script>`、`onerror=`、`javascript:` 的内容，保存到数据库后已被清洗。
- `GET /product/list`、`GET /app/product/list` 的响应里没有 `detail`；`GET /product/{id}`、`GET /app/product/{id}` 有。
- 小程序详情页图片不超出屏幕宽度；`detail` 为空时不显示"商品详情"区块。
- 现有的商品编辑（规格、数量、限购等）保存不受影响；销量自增（`PaymentServiceImpl.incrementSalesCount` 中 `getById → updateById`）不会清空 `detail`。

**涉及文件**：`Product.java`、`ProductMapper.java`、`ProductService(Impl).java`、`ProductController.java`、`AppProductController.java`、`delta-admin-ui/package.json`、`components/RichTextEditor.vue`、`views/product/ProductForm.vue`、`delta-mp/utils/richText.js`、`delta-mp/pages/product/detail.vue`

---

## 7. P4 客户充值满赠

**目标**：后台可配置"充值满 X 元送 Y 元"，充值到账时自动赠送，赠送金额进入余额。

**现状**：
- 小程序 `pages/wallet/recharge.vue` 已支持预设金额和自定义金额（1～50000 元，最多两位小数），点击后通过企微客服打开 H5，由服务号 JSAPI 收款。**自定义金额能力已有，不用再开发。**
- 后端：`PayController.recharge`（`POST /pay/recharge`）调用 `PaymentServiceImpl.createWalletRechargePayment` 创建 `biz_type = WALLET_RECHARGE` 的支付单，签发 `R.` 开头的 payToken；回调 `handleWxPayV3Notify → creditWalletRecharge`：校验金额 → 用"PAYING → PAID 条件更新"保证只入账一次 → 加余额 → 写 `RECHARGE` 流水 → `pointsService.addPointsByRecharge`。
- 积分预览在前端 `calcPoints` 里写死，与后端 `PointsService` 的储值规则保持一致。

**业务规则（D3、D4）**：
1. 规则字段：`min_amount`（满多少）、`gift_amount`（送多少）。
2. 命中多档时只取 `min_amount` 最大的一档，不累加。
3. 创建充值单时计算赠送金额，并快照到 `payment.gift_amount`；之后规则变更不影响已创建的单。
4. 到账 = 本金 + 赠送，进入同一个余额，使用上没有区别。
5. 积分只按本金（`addPointsByRecharge(userId, payment.getAmount())` 保持不变）。
6. 校验：`min_amount > 0`、`gift_amount > 0`、`gift_amount < min_amount`；启用状态的规则中 `min_amount` 不能重复（新增、修改、启用时都要校验）。
7. 没有启用的规则时，充值行为与现在完全一致。

**数据库**（新脚本，如 `V20261211__recharge_gift_rule.sql`）：
- 新表 `recharge_gift_rule`：`id bigint 自增`、`min_amount decimal(10,2) not null`、`gift_amount decimal(10,2) not null`、`status tinyint not null default 1`（1 启用、0 停用）、`sort_order int not null default 0`、`deleted tinyint not null default 0`、`created_at`、`updated_at`。
- `payment` 新增 `gift_amount decimal(10,2) not null default 0 comment '充值赠送金额快照'`。

**实施步骤**：
1. `delta-pay`：实体 `RechargeGiftRule`（`@TableLogic deleted`）、`RechargeGiftRuleMapper`、`RechargeGiftRuleService(Impl)`，提供：
   - `List<RechargeGiftRule> listEnabled()`：按 `min_amount` 升序；
   - `BigDecimal resolveGift(BigDecimal amount)`：返回命中档的赠送金额，未命中返回 `0.00`；
   - 后台增删改与启停（含规则 6 的校验）。
   - 把"取最高一档"写成纯函数（如 `RechargeGiftRules.pick(rules, amount)`）并配单测。
2. `Payment` 实体新增 `giftAmount`。`createWalletRechargePayment` 中 `payment.setGiftAmount(rechargeGiftRuleService.resolveGift(normalized))`。
3. `creditWalletRecharge`：在写完 `RECHARGE` 流水后，若 `giftAmount > 0`，余额再加 `giftAmount`，写 `RECHARGE_GIFT` 流水（`balanceBefore` 为加本金后的余额，备注"充值赠送（满X送Y）"，`relatedPaymentId` 为该充值单）。两次加款在同一事务、同一把钱包锁内完成；最终余额 = 原余额 + 本金 + 赠送。
4. 接口：
   - C 端：`GET /pay/recharge/gift-rules`（`PayController`，需要登录）返回 `[{minAmount, giftAmount}]`。
   - `POST /pay/recharge` 返回值新增 `giftAmount`。
   - 后台（`delta-admin` 新建 `AdminRechargeGiftRuleController`，前缀 `/admin/recharge-gift-rule`）：`GET /list`、`POST`（新增）、`PUT`（修改，带 id）、`PUT /{id}/status?status=`、`DELETE /{id}`，写接口加 `@OpLog(module = "system", operation = "...")`。
5. H5：`H5OrderView` 新增 `giftAmount` 字段（订单场景传 `null`），`H5PayController.buildRechargeView` 填入；`h5pay.vue` 在充值场景、`giftAmount > 0` 时显示"赠送 ¥Y，到账 ¥(X+Y)"。
6. 后台页面：`delta-admin-ui/src/views/user/RechargeGiftRule.vue`（表格 + 新增/编辑弹窗 + 启停开关 + 删除确认）；`router/index.js` 在"用户管理"下加子路由 `recharge-gift`，标题"充值赠送规则"，`roles: ['admin']`（D15）；API 函数加在 `src/api/business.js`。
7. 小程序 `recharge.vue`：
   - `onShow` 时拉取规则；规则为空时页面与现在完全一致。
   - 预设金额按钮下方展示档位标签（如"充 500 送 20"），点击标签直接选中该金额。
   - 金额卡片里展示"赠送 ¥Y，到账 ¥(X+Y)"，在现有积分预览旁边。
   - `delta-mp/api/pay.js` 新增 `getRechargeGiftRules()`；`wallet/index.vue` 的 `TX_TYPE_MAP` 增加 `RECHARGE_GIFT: '充值赠送'`、`CONSUMPTION: '订单支付'`。

**不在范围**：充值退款；赠送余额的使用限制；修改积分规则；新增充值渠道。

**验收**：
- 配置"100 送 5、500 送 30"：充 99 不送；充 100 送 5；充 600 送 30（不是 35）。
- 回调重复到达：只入账一次、只赠送一次。
- 用户流水里有 `RECHARGE` 和 `RECHARGE_GIFT` 两条；积分只按本金计算。
- 创建充值单后修改规则，该单仍按创建时的赠送金额到账。
- 停用全部规则后，充值流程、页面与改动前一致。
- 后台：重复的启用档位、`gift ≥ min` 都会被拒绝并给出提示。

**涉及文件**：`PaymentServiceImpl.java`、`PayController.java`、`H5PayController.java`、`H5OrderView.java`、`Payment.java`、新的规则实体/Mapper/Service/规则类/单测、`AdminRechargeGiftRuleController.java`、迁移脚本、`delta-admin-ui`（`api/business.js`、`router/index.js`、`views/user/RechargeGiftRule.vue`）、`delta-mp`（`pages/wallet/recharge.vue`、`pages/wallet/index.vue`、`pages/order/h5pay.vue`、`api/pay.js`）

---

## 8. P5 首单折扣

**目标**：首单支付金额不变；系统统计、抽佣、打手结算、积分按折后金额计算；折扣金额自动进入用户余额。默认 5%，可配置。

**示例**：首单实付 100 元，折扣率 5%：用户实际支付 100 元；订单折后金额 95 元；返还 5 元进入用户余额。

### 8.1 金额口径总表（P5b、P6 共用）

定义 `结算基数 = COALESCE(effective_amount, amount)`，代码里统一用 `OrderAmounts.settleBase(order)`（P5a 新建）。

**改为结算基数的位置：**

| 位置 | 说明 |
|---|---|
| `delta-admin/.../listener/SettlementEventListener.onOrderConfirmed` | `BigDecimal orderAmount = order.getAmount()` 改为结算基数；抽佣、打手/队友分成、线下服务费、转介绍费（`applyReferral` 用同一个 `orderAmount`）随之生效 |
| `delta-player/.../controller/PlayerOrderController`（自定义分成上限，`playerTotal = order.getAmount() × (1 − rate)`） | 改为结算基数 |
| `delta-user/.../listener/UserPointsOrderListener` | 传给 `addPointsByOrder` 的金额改为结算基数 |
| `delta-common/.../mapper/StatsMapper` | `sumOrderAmountByDate`、`sumTotalOrderAmount`、`orderTrend7Days`、`orderTrend7DaysDt`、`incomeDailyStatsByRange`、`incomeDailyOrderDetailsByRange`、`incomeDailyConfirmStatsByRange`、`incomeDailyConfirmOrderDetailsByRange`（`amount` 和 `commissionIncome = amount − settle_amount` 都要改）、`userSpendingRank`、`sumOrderAmountByDateRange`：SQL 中订单表的 `amount` 改为 `COALESCE(effective_amount, amount)`（带别名 `o.` 的写成 `COALESCE(o.effective_amount, o.amount)`），返回列的别名保持不变 |
| 打手端小程序 `delta-mp/pages-player/hall/index.vue`、`pages-player/order/detail.vue` | `incomeAmount()` 与"订单金额"展示改用 `order.effectiveAmount ?? order.amount` |

**保持 `order.amount`（实付）不变的位置，不要改：**

| 位置 | 原因 |
|---|---|
| `PaymentServiceImpl` 中支付单金额、余额扣款 | 用户实际支付金额 |
| `H5PayController`、`OrderController` 中 `buildOrderCouponView(..., order.getAmount())` | 用户侧展示 |
| `WxKfService`（客服消息里的金额）、`NotificationEventListener`（用户订阅消息）、`AdminOrderNotifyListener`（语音播报） | 面向用户、运营的实付金额 |
| `OrderForceRules.refundAllowed(...)`、`CsComplaintController` 全额退款金额 | 退款上限 = 实付 |
| `PlayerIncomeServiceImpl.deductForOrderRefund`、`clawReferral` / `PlayerReferralRules.clawbackDue` | 退款金额是实付口径，比例的分母必须用实付 |
| `CsRelayController` 订单金额展示 | 客服侧展示 |
| `StatsMapper` 中所有 `payment` 表口径的方法（`sumPaidGross*`、`*Refund*`、`countPaidOrders*`、`paidGrossTrend7Days` 等）、`ScheduledTaskMapper` 日统计 | D9：实收口径 |

### 8.2 P5a 配置、字段、规则类（默认关闭）

**目标**：建好数据结构、开关和纯计算规则，不改变任何现有行为。

**脚本**（如 `V20261212__first_order_rebate.sql`）：

```sql
ALTER TABLE `order`
  ADD COLUMN `is_first_order` tinyint NOT NULL DEFAULT 0 COMMENT '是否首单：1是 0否（支付成功时置位）',
  ADD COLUMN `first_order_rebate_rate` decimal(5,4) DEFAULT NULL COMMENT '首单折扣率快照',
  ADD COLUMN `first_order_rebate_amount` decimal(10,2) NOT NULL DEFAULT 0.00 COMMENT '首单返还金额',
  ADD COLUMN `first_order_rebate_clawed_amount` decimal(10,2) NOT NULL DEFAULT 0.00 COMMENT '首单返还已回收金额',
  ADD COLUMN `effective_amount` decimal(10,2) DEFAULT NULL COMMENT '折后金额(统计/结算口径)，NULL 表示同 amount',
  ADD KEY `idx_user_first_order` (`user_id`, `is_first_order`);
```

外加两条 `sys_config`（`config_group = '订单配置'`）：

| config_key | config_name | value_type | 默认值 | remark |
|---|---|---|---|---|
| `order.first_order_rebate_enabled` | 首单折扣开关 | boolean | `false` | 开启后，用户第一笔非体验单订单支付成功时按比例返还到余额 |
| `order.first_order_rebate_rate` | 首单折扣率 | number | `0.05` | 0～0.5，如 0.05 表示 5%；超出范围视为关闭 |

**代码**：
1. `Order` 实体新增：`Integer isFirstOrder`、`BigDecimal firstOrderRebateRate`、`BigDecimal firstOrderRebateAmount`、`BigDecimal firstOrderRebateClawedAmount`、`BigDecimal effectiveAmount`。
2. `delta-order` 新建 `com.delta.order.service.OrderAmounts`：`static BigDecimal settleBase(Order o)`，返回 `effectiveAmount != null ? effectiveAmount : amount`。
3. `delta-pay` 新建纯函数类 `com.delta.pay.service.FirstOrderRebateRules`：
   - `BigDecimal parseRate(String raw)`：非数字、`≤ 0`、`> 0.5` 返回 `null`（表示关闭）；
   - `BigDecimal rebate(BigDecimal amount, BigDecimal rate)`：`amount × rate`，2 位小数 `HALF_UP`；
   - `BigDecimal clawbackDue(BigDecimal amount, BigDecimal rebate, BigDecimal clawed, BigDecimal refundAmount)`：P5c 用，规则见 8.4。
4. 上面两个类配单测：`OrderAmountsTest`、`FirstOrderRebateRulesTest`（含 100 × 0.05 = 5.00、33.33 × 0.05 = 1.67、非法率、退款比例等边界）。

**不在范围**：任何业务流程接入。

**验收**：脚本可在测试库执行；单测通过；开关保持关闭，所有现有流程与改动前一致。

### 8.3 P5b 支付判定、返还入账、口径切换

**前置**：P5a 已合入、脚本已执行。

**实施步骤**：
1. **修复余额支付事务失效**（见 2.6 第 1 条）。
2. **抽出公共方法** `PaymentServiceImpl.completeOrderPayment(Order order, String operatorType, Long operatorId, String progressContent)`，内容为两条支付路径中"订单置 PAID → 记进度 → 销量 +1 → 核销优惠券 → 删 `order:pay_timeout:{id}` → 发 `ORDER_PAID` 事件 → 指定打手自动指派"这一段（对应 `doBalancePay` 和 `handleWxPayV3Notify` 中的重复代码），最后调用首单处理。两处都改为调用它；`progressContent` 分别传"余额支付成功"、"微信支付成功"。
3. **新建** `delta-pay` 的 `FirstOrderRebateService(Impl)`，方法 `void applyIfEligible(Order order)`，调用方保证已持有该用户的钱包锁：
   1. 开关为 `"true"` 且 `parseRate` 不为 null，否则直接返回。
   2. 当前订单的商品是体验单（`trialOrderService.isTrialProduct(productService.getById(order.getProductId()))`）则返回。
   3. 资格判定（D6、D7）：
      - 存在同一用户的其他订单 `is_first_order = 1` → 不符合；
      - 查询该用户其他已支付过的订单：`payment` 表中 `user_id = ? AND biz_type = 'ORDER' AND paid_at IS NOT NULL AND order_id <> 当前订单`，去重得到订单 id，逐个加载订单与商品；**只要有一个不是体验单** → 不符合（找到即停止）。
   4. 计算 `rebate = rebate(order.amount, rate)`，为 0 则返回。
   5. 条件更新订单（幂等）：`UPDATE `order` SET is_first_order = 1, first_order_rebate_rate = ?, first_order_rebate_amount = ?, effective_amount = amount − rebate WHERE id = ? AND is_first_order = 0`（用 `LambdaUpdateWrapper` 实现）；影响行数为 0 则返回。
   6. 用户余额加 `rebate`（钱包不存在时先 `initWallet`），写流水 `FIRST_ORDER_REBATE`，备注"首单返还，订单号 xxx"，`relatedOrderId` 为当前订单。
4. **加锁**：
   - 余额支付路径：`createBalancePayment` 已持有 `wallet:{userId}`，直接调用，不能再次加锁。
   - 微信回调路径：调用 `completeOrderPayment` 前获取 `wallet:{userId}`（`setIfAbsent`，10 秒）；获取失败抛 `BusinessException`，让事务回滚、微信稍后重试回调。
5. **口径切换**：按 8.1 的"改为结算基数"表逐项修改。
6. **展示**：
   - 小程序用户端 `pages/order/detail.vue`：`isFirstOrder === 1` 时显示"首单返还 ¥X（已存入余额）"。
   - 后台 `views/order/OrderList.vue` 订单详情：首单订单显示"首单返还 ¥X / 折后金额 ¥Y"。
   - `pages/wallet/index.vue` 的 `TX_TYPE_MAP` 增加 `FIRST_ORDER_REBATE: '首单返还'`、`FIRST_ORDER_REBATE_CLAWBACK: '首单返还扣回'`（若 P4 未做，同时补 `CONSUMPTION: '订单支付'`）。

**不在范围**：退款回收（P5c）；支付前的"预计返还"提示；历史订单补发。

**验收**：
- 开关关闭：所有流程与改动前一致。
- 开关开启：新用户首单 100 元（余额支付、微信支付各验一次），余额 +5，流水有 `FIRST_ORDER_REBATE`，订单 `effective_amount = 95`；订单确认后，打手分成、抽佣、转介绍费、收益日报、积分都按 95 元计算；`payment` 口径 GMV 仍为 100。
- 同一用户先后创建两个待支付订单：先支付的为首单，后支付的不是。
- 微信回调重复到达，只返还一次。
- 体验单不返还；用户先买体验单、再买普通单，普通单仍是首单。
- 已有非体验单支付记录的老用户，开关开启后也不是首单。
- 余额支付中途失败（模拟异常）时余额、支付单、订单都不变（验证事务修复）。

### 8.4 P5c 退款回收返还金额

**前置**：P5b 已合入。

**规则（D10）**：
- 只处理 `is_first_order = 1` 且 `first_order_rebate_amount > 0` 的订单。
- 本次应回收 `due = clawbackDue(amount, rebate, clawed, refundAmount)`：
  - 剩余可回收 `left = rebate − clawed`，`left ≤ 0` 时为 0；
  - 全额退款（`refundAmount ≥ amount`）时 `due = left`；
  - 部分退款时 `due = min(left, rebate × refundAmount / amount)`，2 位小数 `HALF_UP`。
- 可用余额（余额 − 冻结）必须不少于本次应回收金额，并一次性扣回。不足时抛业务异常，退款整体失败，此时尚未调用微信退款。
- 扣回成功后，订单 `first_order_rebate_clawed_amount += due`，流水 `FIRST_ORDER_REBATE_CLAWBACK` 金额为 `−due`。

**实施步骤**：
1. `FirstOrderRebateService` 的 `clawbackOnRefund(Order order, BigDecimal refundAmount)`：可用余额不足时抛业务异常。
2. 在 `PaymentServiceImpl.refund(paymentId, ...)` 和 `refundByOrderId(orderId, refundAmount, reason)` 中，于 `processRefund(...)` **之前**调用（`processRefund` 会调用微信退款接口，属于外部副作用，放最后，这样回收出错时整个事务回滚、不会出现"微信已退款但库没改"）。所有退款入口（用户取消 `RefundEventListener`、后台/客服强制退款、仲裁全额/部分退款）都走这两个方法。
3. 扣余额加钱包锁 `wallet:{userId}`；获取失败则抛异常，本次退款整体失败、提示稍后重试（此时还没调用微信）。

**不在范围**：打手侧扣回逻辑（保持现状）。

**验收**：
- 首单 100 元全额退款：余额扣回 5，`clawed = 5`。
- 首单退 50 元：扣回 2.50；再退剩余部分时最多扣到累计 5（当前实现退款后支付单状态变为 `REFUNDED`，不能二次退款，此项用单测覆盖规则即可）。
- 余额只剩 2 元时全额退款：退款失败，余额和订单都不变。余额补足 5 元后可以退款，并扣回 5 元。
- 非首单订单退款行为不变。

**涉及文件（P5 整体）**：`Order.java`、`OrderAmounts.java`、`FirstOrderRebateRules.java`、`FirstOrderRebateService(Impl).java`、`PaymentServiceImpl.java`、`SettlementEventListener.java`、`PlayerOrderController.java`、`UserPointsOrderListener.java`、`StatsMapper.java`、`delta-mp/pages/order/detail.vue`、`delta-mp/pages/wallet/index.vue`、`delta-mp/pages-player/hall/index.vue`、`delta-mp/pages-player/order/detail.vue`、`delta-admin-ui/src/views/order/OrderList.vue`、迁移脚本、单测

---

## 9. P6 组合支付（微信 + 余额）

**目标**：用户支付订单时，可以用余额抵扣一部分，其余用微信支付。

**现状**：
- 微信支付的唯一入口是"小程序 `pay.vue` → `GET /pay/kf/token/{orderId}` 签发 payToken → 企微客服 → H5 `h5pay.vue` → `POST /pay/h5/prepay`（服务号 JSAPI）→ 回调 `POST /pay/wx/notify`"。`PayController.wxPay`（`/pay/wx/{orderId}`，小程序原生支付）前端已不用，**不支持组合支付，保持不变**。
- payToken 格式（`PayTokenServiceImpl`）：订单 `orderId.userId.exp.jti.sig`（5 段），充值 `R.paymentId.userId.exp.jti.sig`（6 段）；`sig` 为对前面内容做 HMAC-SHA256 后截取 16 字节，再 base64url。`WxKfService` 会调用 `payTokenService.reissue(payload)` 重新签发。
- 余额支付：`createBalancePayment` → `doBalancePay`，一单一条 `payment`。
- 退款 `refundByOrderId` 用 `getOne(... PAID LIMIT 1)`；积分用 `CrossModuleMapper.selectOrderPayMethod` 判断是否为余额支付。二者都默认一个订单只有一条已支付记录。
- 超时取消：Redis key 过期监听 `OrderPayTimeoutListener` 和定时任务 `OrderAutoCancelTask`，都在 `delta-common` 中用 SQL 直接改订单状态，**无法调用钱包服务**。

### 9.1 业务规则

1. 只在选择"联系客服支付"（微信）时出现"使用余额抵扣"开关，默认关闭；纯余额支付、纯微信支付流程不变。
2. 抵扣额（D11）：`a = min(可用余额, 订单额 − 0.01)`，微信金额 `b = 订单额 − a`（`b ≥ 0.01`）。`a` 和 `b` 都由服务端在预下单时计算，不信任前端传值。
3. 可用余额 ≥ 订单额时，前端不显示抵扣开关（引导用户直接用余额支付）；可用余额为 0 时也不显示。
4. 同一订单同一时刻最多只有一组"支付中"的组合支付。用户改用纯微信或纯余额支付时，先释放该订单原有的组合支付（见 9.3）。

### 9.2 P6a 余额原子操作（无行为变化）

**实施步骤**：
1. `WalletMapper` 新增原子更新（`@Update`，返回影响行数）：
   - `freeze(userId, amt)`：`SET frozen_amount = frozen_amount + #{amt} WHERE user_id = #{userId} AND balance - frozen_amount >= #{amt}`
   - `unfreeze(userId, amt)`：`SET frozen_amount = frozen_amount - #{amt} WHERE user_id = #{userId} AND frozen_amount >= #{amt}`
   - `deductFrozen(userId, amt)`：`SET balance = balance - #{amt}, frozen_amount = frozen_amount - #{amt} WHERE user_id = #{userId} AND frozen_amount >= #{amt} AND balance >= #{amt}`
   - `deductAvailable(userId, amt)`：`SET balance = balance - #{amt} WHERE user_id = #{userId} AND balance - frozen_amount >= #{amt}`
   - `credit(userId, amt)`：`SET balance = balance + #{amt} WHERE user_id = #{userId}`
   - `deductUpTo(userId, amt)`：`SET balance = balance - LEAST(balance, #{amt}) WHERE user_id = #{userId}`（若 P5c 已建则复用）
2. `WalletService` 暴露同名方法，返回 `boolean`（影响行数 > 0）。
3. 替换现有读后写：`doBalancePay`（`deductAvailable`，返回 false 时抛"余额不足"）、`creditWalletRecharge`（`credit`）、`processRefund` 的余额分支（`credit`）；P4/P5 已合入时，赠送、首单返还、回收也一并替换。流水所需的 `before/after`：原子更新后在同一事务内重新查询钱包得到 `after`，`before = after ∓ 金额`。
4. 保留现有 Redis 钱包锁。
5. 若 P5b 尚未修复余额支付事务失效（2.6 第 1 条），在本任务修复。
6. 单测（Mockito）：Mapper 返回 0 时 `doBalancePay` 抛"余额不足"；流水的 `before/after` 计算正确。

**不在范围**：`AdminUserController.adjustBalance`（可选，不强制）；打手钱包。

**验收**：余额支付、充值到账、余额退款在测试环境回归结果与改动前一致；单测通过。

### 9.3 P6b 后端服务层

**前置**：P6a 已合入。本任务只做服务层与内部逻辑，**不新增对外入口**（入口由 P6c 接入），合入后线上行为除退款重构外不变。

**数据库**（`V20261216__combo_payment.sql`，`V20261215` 已被分类黑名单占用）：`payment` 新增 `related_payment_id bigint DEFAULT NULL COMMENT '组合支付：余额部分指向对应的微信支付单'`，加索引。

**支付记录模型**：

| 记录 | `pay_method` | `amount` | 状态 |
|---|---|---|---|
| 微信部分 | `WECHAT` | b | `PAYING` → `PAID`；被替换或关闭时为 `FAILED` |
| 余额部分 | `BALANCE` | a | `PAYING`（已冻结 a）→ `PAID`（扣除冻结）；释放时为 `FAILED`（解冻）。`related_payment_id` = 微信部分 id |

**`PaymentService` 新增方法**：
1. `Payment prepareComboPayment(Long orderId, Long userId)`：校验订单状态、归属、截止时间（与 `createWxPayment` 相同）；持钱包锁，先释放该订单已有的组合支付，再计算 a、b（a ≤ 0 时退化为普通微信支付单）；`freeze(a)` 失败则抛"余额已变动，请重试"；创建微信单（b）与余额单（a），返回微信单。
2. `void releaseComboPayment(Long orderId, String reason)`：对该订单状态为 `PAYING` 的余额单执行 `unfreeze` 并置 `FAILED`；对应的 `PAYING` 微信单调用微信关单接口（`JsapiServiceExtension.closeOrder`，参数 `outTradeNo = paymentNo`、`mchid`，关单失败只记 `warn` 日志），然后置 `FAILED`。
3. `createWxPayment`（纯微信）与 `createBalancePayment`（纯余额）开始前，先调用 `releaseComboPayment`。
4. `createWxPayment` 复用已有 `PAYING` 微信单的逻辑，只复用**没有关联余额单**的那条。

**微信回调（`handleWxPayV3Notify` 订单分支）改造**：
1. 金额校验：回调金额（分）必须等于该微信单 `amount`，不一致记 `error` 日志并抛异常（与充值分支一致）。
2. 微信单状态为 `FAILED`，或订单已不是 `PENDING_PAYMENT`（D14）：微信单记 `wxTransactionId`、置 `PAID`，然后对该笔金额全额发起微信退款（原因"订单已关闭，自动退款"），并释放关联的冻结，**不改订单**，打 `error` 日志。
3. 正常情况：持钱包锁，微信单置 `PAID`；若有关联的 `PAYING` 余额单，执行 `deductFrozen(a)`、余额单置 `PAID` 并写 `paid_at`、写 `CONSUMPTION` 流水（`−a`，备注"组合支付-余额部分"）；然后调用 `completeOrderPayment`（P5b 抽出；若 P5b 未做，本任务按 8.3 第 2 步抽出）。
4. 重复回调：微信单已 `PAID` 时直接返回（现有逻辑）。

**补偿定时任务**：新建 `delta-pay` 的 `ComboPaymentReleaseTask`（`@Scheduled(cron = "0 */5 * * * ?")`，用 `RedisService.tryLock("lock:task:combo_release", 4, TimeUnit.MINUTES)`，参考 `OrderAutoCancelTask`）：扫描 `pay_method = 'BALANCE' AND status = 'PAYING'` 的记录，订单状态为 `CANCELLED`，或订单仍为 `PENDING_PAYMENT` 但已超过 `pay_deadline` 5 分钟时，调用 `releaseComboPayment`。若订单已是 `PAID` 而余额单仍为 `PAYING`，说明数据不一致，只打 `error` 日志，不做处理。

**退款（D12）**：
- 对外签名不变。`refundByOrderId(orderId, R, reason)`：取订单所有 `PAID` 的支付单，`微信退 = min(R, 微信单 amount)`，`余额退 = R − 微信退`；微信部分调用微信退款（`total` 用**微信单自己的** `amount`），余额部分 `credit` 并写 `REFUND` 流水；每条记录各自写 `refund_no/refund_amount/refund_time/refund_reason`，状态置 `REFUNDED`。
- `refund(paymentId, R, reason)`（仅 `CsComplaintController` 仲裁使用）：通过 `paymentId` 找到订单，按订单退款处理。
- 外部副作用放最后：先完成数据库内的余额退款与首单回收，最后调用微信退款。
- 只有一条支付记录的老订单，结果必须与改动前一致。

**积分（D13）**：
- `CrossModuleMapper` 新增 `selectOrderWechatPaidAmount(orderId)`：`SELECT COALESCE(SUM(amount),0) FROM payment WHERE order_id = #{orderId} AND pay_method = 'WECHAT' AND paid_at IS NOT NULL`（若有自动退款的记录，需排除）。
- 把"余额支付不加积分"的判断从 `PointsService.addPointsByOrder` 移到 `UserPointsOrderListener`：`积分基数 = 结算基数 × 微信实付 / order.amount`；微信实付为 0（纯余额）时不加积分；纯微信时比例为 1，与现状一致。`PointsService` 中对 `selectOrderPayMethod` 的判断删除。

**后台展示**：`Order` 增加非数据库字段 `wechatPaidAmount`、`balancePaidAmount`，由 `OrderDisplayEnricher.enrich` 通过 `CrossModuleMapper` 新查询填充（只在详情填充，列表不填）；`OrderList.vue` 订单详情显示"微信 ¥b + 余额 ¥a"。

**不在范围**：前端页面、payToken（P6c）；小程序原生支付 `/pay/wx/{orderId}`。

**单测**：抵扣额计算（余额 0、余额小于订单额、余额等于订单额、订单额 0.01）；退款分配（全额、部分、只退到微信部分、跨到余额部分）；积分比例。

**验收（测试环境，用测试接口或临时开关触发 `prepareComboPayment`）**：
- 冻结后，可用余额减少 a；同一用户其他订单用余额支付不能动用被冻结的部分。
- 补偿任务能释放已取消订单的冻结。
- 纯余额、纯微信支付和各类退款回归通过。

### 9.4 P6c 接口、payToken 与页面

**前置**：P6b 已合入。

**payToken**：
1. 新格式 `B.orderId.userId.exp.jti.sig`（6 段，签名内容为 `B.orderId.userId.exp.jti`），表示"订单支付 + 使用余额抵扣"。
2. `PayTokenPayload` 新增 `boolean useBalance`，保留现有构造器（默认 false）；`verify` 识别 `B` 前缀；`issue(orderId, userId, useBalance)`；`reissue` 保留 `useBalance`。
3. 旧的 5 段 token 一律按 `useBalance = false` 处理（已发出的链接仍可用）。
4. 单测补充到 `PayTokenServiceImplTest`：B 格式签发与校验、篡改前缀后校验失败、`reissue` 保留标记。

**接口**：
1. `GET /pay/kf/token/{orderId}?useBalance=true|false`（默认 false）。
2. `GET /pay/h5/order`：`H5OrderView` 增加 `balanceDeductAmount`、`wechatPayAmount`（按当前可用余额预估；`useBalance = false` 时分别为 0 和订单额）。
3. `POST /pay/h5/prepay`：`useBalance = true` 时调用 `prepareComboPayment`，否则走 `createWxPayment`；用返回的微信单（金额 b）向服务号预下单；返回的参数里增加 `wechatPayAmount`、`balanceDeductAmount`（字符串）。

**小程序 `pages/order/pay.vue`**：
1. 钱包可用余额 = `balance − frozenAmount`（`GET /user/wallet` 已返回 `frozenAmount`）；余额支付项的"余额"显示改为可用余额。
2. 选中"联系客服支付"且 `0 < 可用余额 < 订单额`、且不在审核模式时，显示"使用余额抵扣"开关，文案"可抵扣 ¥a，还需微信支付 ¥b"。
3. 支付时 `getPayKfToken(orderId, useBalance)`；`delta-mp/api/pay.js` 改为 `get(\`/pay/kf/token/${orderId}\`, { useBalance })`。

**H5 `pages/order/h5pay.vue`**：
1. 订单场景下 `balanceDeductAmount > 0` 时，金额区显示"订单金额 / 余额抵扣 / 微信支付"三行，大号金额显示微信支付额。
2. 预下单返回的实际金额与展示不一致时，先更新展示并 toast 提示"余额已变动，已按最新金额支付"，再拉起支付。
3. 预下单报"余额已变动"时提示用户返回小程序重新发起。
4. 支付成功、取消、已支付（错误码 4010）的处理沿用现有逻辑。

**小程序 `pages/wallet/index.vue`**：`frozenAmount > 0` 时在余额下方显示"支付中冻结 ¥x"。

**不在范围**：小程序原生支付；自定义抵扣金额。

**验收（人工，测试环境真实支付）**：
- 余额 30 元、订单 100 元：开启抵扣 → 客服 H5 显示抵扣 30、微信 70 → 支付成功 → 订单为已支付，余额为 0，流水有 `CONSUMPTION −30`，两条支付单都是 `PAID`。
- H5 打开后不支付：订单超时取消后 5 分钟内冻结释放，余额恢复可用。
- 第一次开启抵扣、放弃支付，再关闭抵扣用纯微信支付：旧组合支付被释放，余额不被扣。
- 组合支付订单全额退款：微信退 70、余额退 30；部分退款 80 元：微信退 70、余额退 10。
- 开关关闭、旧版 H5 链接（5 段 token）：与改动前一致。
- 首单（P5 开启时）组合支付：返还按订单额 100 元计算，只返还一次。

**涉及文件（P6 整体）**：`WalletMapper.java`、`WalletService(Impl).java`、`Payment.java`、`PaymentService(Impl).java`、`ComboPaymentReleaseTask.java`、`PayController.java`、`H5PayController.java`、`H5OrderView.java`、`PayTokenPayload.java`、`PayTokenService(Impl).java`、`CrossModuleMapper.java`、`PointsService.java`、`UserPointsOrderListener.java`、`CsComplaintController.java`、`Order.java`、`OrderDisplayEnricher.java`、迁移脚本、单测；`delta-mp`（`pages/order/pay.vue`、`pages/order/h5pay.vue`、`pages/wallet/index.vue`、`api/pay.js`）；`delta-admin-ui/src/views/order/OrderList.vue`

---

## 附录 A 新增资金流水类型

| `transaction.type` | 含义 | 所属任务 | 小程序 `TX_TYPE_MAP` 文案 |
|---|---|---|---|
| `RECHARGE_GIFT` | 充值赠送 | P4 | 充值赠送 |
| `FIRST_ORDER_REBATE` | 首单返还 | P5b | 首单返还 |
| `FIRST_ORDER_REBATE_CLAWBACK` | 首单返还扣回 | P5c | 首单返还扣回 |
| `CONSUMPTION`（已有，缺映射） | 订单支付 / 组合支付余额部分 | P4 或 P5b 补映射 | 订单支付 |

## 附录 B 新增配置项

| key | 默认值 | 所属任务 |
|---|---|---|
| `order.first_order_rebate_enabled` | `false` | P5a |
| `order.first_order_rebate_rate` | `0.05` | P5a |

## 附录 C 数据库变更汇总

| 表 | 变更 | 所属任务 | 状态 |
|---|---|---|---|
| `product` | 新增 `detail mediumtext` | P3 | 脚本已有（`V20261207`），需确认各环境是否已执行 |
| `recharge_gift_rule` | 新建 | P4 | 未开始 |
| `payment` | 新增 `gift_amount` | P4 | 未开始 |
| `order` | 新增 `is_first_order`、`first_order_rebate_rate`、`first_order_rebate_amount`、`first_order_rebate_clawed_amount`、`effective_amount` 及索引 | P5a | 未开始 |
| `sys_config` | 新增 2 条 | P5a | 未开始 |
| `payment` | 新增 `related_payment_id` | P6b | 脚本已有（`V20261216`），需手工执行 |

## 附录 D 新增接口汇总

| 接口 | 鉴权 | 所属任务 |
|---|---|---|
| `GET /pay/recharge/gift-rules` | 用户登录 | P4 |
| `GET/POST/PUT/DELETE /admin/recharge-gift-rule/**` | ADMIN | P4 |
| `GET /pay/kf/token/{orderId}?useBalance=` | 用户登录（已有接口加参数） | P6c |
| `GET /pay/h5/order`、`POST /pay/h5/prepay` | payToken（已有接口扩展返回字段） | P6c |
