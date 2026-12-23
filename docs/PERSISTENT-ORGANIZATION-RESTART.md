# 当前组织持久化检查

`PersistentOrganizationRestartTest` 使用独立的 PostgreSQL 测试库（迁移链建表、受限运行角色）、真实 Spring/Tomcat loopback HTTP，创建组织成员/部门/协作资料后关闭应用与连接，再启动新的应用验证数据与授权。检查共享文件字节保持、非参与管理员拒绝、策略与停用成员登录拒绝。该测试通过。

这证明本地正常停止后的应用/连接重建，不等于机器故障、在线备份、独立生产数据库、TLS 或成员 DSH 私有会话恢复。旧独立双 Host 发行探针已删除。

`SchemaDeliveryTest` 逐列比对本地开发用的 schema.sql 与迁移链在真实 PostgreSQL 上建出的表；目标环境的 PostgreSQL TLS/备份恢复仍需实测，详见 [数据库配置](ENTERPRISE-DATABASES.md)。成员文件/会话存储和组织库需要分别备份与验收。
