# 新客户独立部署

适用于新服务器、独立 MySQL 8.0 和独立 Redis 实例。原站继续用原来的构建及启动方式。客户工具只生成本地文件，无远程部署、自动建表或自动升级行为。已有客户升级时保留原配置与数据，单独评估增量迁移。

## 1. 一次性创建客户目录

在仓库根目录执行。需要 Python 3.9+、Git 和支持 BCrypt 的 htpasswd（macOS 自带，Linux 可使用 apache2-utils 或 httpd-tools）。本机用 /usr/bin/python3。示例代号为 chen77。

```sh
/usr/bin/python3 deploy/client.py init chen77
```

生成的 deploy/clients/chen77/ 已被 Git 忽略。重复运行会拒绝覆盖。目录内的文件都按敏感资料管理，单独加密备份，禁止放入网站根目录。

- client-chen77.properties 保存数据库、Redis、AES、JWT、支付链接签名及微信配置。不要重新生成已有客户的密钥。
- init.sql 只供全新 MySQL 库首次使用，包含结构、基础配置和随机管理员密码的 BCrypt 哈希。
- account.sql 创建限定本机和该库的应用账号，包含明文随机数据库密码。默认使用 MySQL 8.0 的 partial_revokes=OFF。本机应用通过 127.0.0.1 连接，若启用 skip_name_resolve，按实际匹配地址调整账号主机。
- admin.txt 保存首次管理登录凭据。通过安全渠道交付，首次登录后改密。

## 2. 仅在新客户服务器初始化

先核对目标服务器、MySQL 实例及库名。将上述 SQL 放在该服务器的私有目录，进入该目录，使用有建库、建用户及授权权限的本地管理账号执行。不能加 --force，不能用忽略错误的批量导入模式。

```sh
mysql --no-defaults --protocol=socket -u root -p < init.sql &&
mysql --no-defaults --protocol=socket -u root -p < account.sql
```

首条 CREATE DATABASE 在同名库已存在时会报错停止。不包含删表或覆盖业务数据的命令。DDL 无法整体回滚，中途失败需先核查新库状态。不要再导入根目录历史快照、测试数据或重复跑旧迁移。导入后核对 46 张表、1 个管理员、29 条基础配置和空用户、订单、商品表。应用运行后还会补充内置配置。

## 3. 填写客户配置

- client.domain 填主机名，不带协议、端口或路径。域名同时用于支付通知、H5 支付页、文件链接、API 和 WebSocket。
- 填写 wx.miniapp.appid、secret、订阅模板，完成配置再开启 wx.miniapp.enabled。配置服务号 wx.mp、客服 wx.kf 和微信支付 wx.pay，安装证书文件后再开启 wx.pay.enabled。客服链接和企业 ID 也要填到后台站点配置。
- Redis 使用该客户专用实例，按配置设置密码。相同 Redis 实例的同一逻辑库会共用会话、验证码与缓存。调整端口、上传及证书目录，限制配置和私钥只允许服务账号读取。
- 初始抽成 20%、押金 100 元、延迟入账 5 天，提现时间窗口沿用项目迁移默认值。短信、首单返还默认关闭。体验单根分类为 0。上线前在管理后台确认业务规则、站点名称、客服、商品分类及协议。

## 4. 打包与启动

使用 JDK 17、Maven、Node 和 npm，先在两个前端项目中安装锁文件依赖。构建读取 Git 已跟踪文件的工作区内容，在临时目录中打包，不读取原站环境文件。每次成功后打印新的产物目录。

```sh
/usr/bin/python3 deploy/client.py backend chen77
/usr/bin/python3 deploy/client.py frontend chen77
```

- 后端只上传生成的 delta-admin.jar 和对应 client-chen77.properties 到同一私有工作目录。从该目录运行 java -jar delta-admin.jar，服务管理器也要设置该工作目录。不要附加原站 profile 或环境变量。
- admin/ 部署到站点根目录，h5/ 部署到 /h5/，mp-weixin/ 导入微信开发者工具。Nginx 将 /api/ 去前缀反代到后端，/ws/chat 保留路径并启用 WebSocket，/file/ 指向客户上传目录。配置 HTTPS 及微信后台合法域名后再联调。
- 修改域名或 AppID 后重打前端，修改后端配置后重启客户服务。仅交付对应产物。历史仓库仍有原站配置和数据，不能直接将整个仓库、Git 历史或客户目录打包给客户。

## 维护与检查

schema.sql 基于原快照的纯表结构，补入支付渠道和截至 V20261217 的结构变更。chat_conversation、chat_participant、coupon、user_coupon 按当前实体及查询定义。defaults.sql 只保留通用业务配置。后续新增迁移时同步更新新库基线，避免把历史订单、积分转换和指定分类 ID 的更新带入新库。

```sh
/usr/bin/python3 deploy/test_client.py
```

测试使用临时目录，检查独立密钥、重复初始化保护、种子数据范围和实体字段覆盖。实际数据库导入需在临时 MySQL 实例另测。
