# 企业数据库

企业服务器只交付 PostgreSQL。后台组织、成员、协作、授权、KV单元和原生会话日志共享这一个数据库，但每次操作按真实组织/成员授权。数据库连接角色本身不提供成员隔离。个人单机存储不受企业组合影响。

PostgreSQL：`SPRING_PROFILES_ACTIVE=enterprise-postgres`，显式提供 JDBC_URL/JDBC_USER/JDBC_PASSWORD。由维护账号执行 deploy/postgres/migrations，再授予独立运行角色 workdsh_app 权限；应用禁止自动DDL，见 deploy/postgres/README.md。MySQL 与 SQLite 的配置、schema 和驱动已移除，不再支持。

不带 Profile 启动时使用 H2（PostgreSQL 模式，由 schema.sql 建表），只用于本地开发和 `scripts/test-admin-packaged.py` 制品自检，不能作为客户库。`SchemaDeliveryTest` 逐列比对 schema.sql 与迁移链在真实 PostgreSQL 上建出的表（类型、长度、非空、主键），两者不一致时测试失败；新增表或列时两处都要改。

当前开发态只初始化新验收库，不兼容迁移旧测试账号、旧单模型数据、Runtime专属授权或订单。旧库不被自动重置或搬迁；不能把新schema脚本直接用于现有数据库。V006补齐当前多模型配置、内部Key与官方transport签名存储；V007增加独立Desktop可见正文/回执/墓碑表。

member_secrets与member_secret_records按组织/成员/引用或record key隔离；使用AES-256-GCM并绑定归属作为AAD，32字节随机密钥Base64通过WORKDSH_SECRETS_ENCRYPTION_KEY提供。服务间接口还要求WORKDSH_SECRETS_SERVICE_KEY与有效成员Bearer，不接受目标成员ID；key不下发浏览器。记录更新采用CAS，删除保留修订墓碑。

桌面原生会话与工作区保存在员工设备。后台只存储账号授权、协作数据、模型配置及已授权同步的可见正文，不承担 Agent 运行存储。

member_desktop_body_sessions/records/receipts保存成员Bearer正文接收的归属、追加正文与幂等回执。它们与正式Web原生日志表分离；删除正文保留revision/摘要墓碑。详见[接口契约](DESKTOP-VISIBLE-SESSIONS-API.md)。

多模型配置保存在organization_model_providers，供应商Key仅服务器解密使用；organization_model_gateway保存内部Key摘要，另有加密副本供管理员主动查看并审计。协议归各接口，不保留单模型配置表或读回退。server_transport_records保存加密签名状态，不以组织模型Key作为成员身份。

后端测试全部跑在真实 PostgreSQL 上：每个测试类拿到一个新库，由维护账号按交付方式执行迁移链和 runtime-grants.sql，应用以受限角色 workdsh_app、`enterprise-postgres` Profile 连接。本地执行 `python3 scripts/test-server.py`（Docker 起临时 postgres:16，先验证交付迁移脚本可重复执行，再跑 `mvn verify`），CI 执行同一条命令；没有测试库时测试直接失败，不会跳过。已有数据库可通过 WORKDSH_TEST_POSTGRES_URL/USER/PASSWORD 指定，账号需要建库和建角色权限，且该实例上 workdsh_app 的密码会被重置，只能指向专用测试实例。这些测试不能替代目标环境的 PostgreSQL 版本/TLS/备份恢复验收。
