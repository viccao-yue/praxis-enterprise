# 桌面 MCP / Skill 配置下发

企业控制台分别维护 MCP 与 Skill 目录（独立 revision），并支持按部门、成员覆盖启用状态。桌面端登录后主动拉取生效配置；服务器不向桌面推送。

## 管理端

| 方法 | 路径 | 说明 |
| ---- | ---- | ---- |
| GET/PUT | `/api/admin/tooling/mcp` | MCP 目录；`env`/`headers` 值不回传明文，仅 `hasValue` |
| GET/PUT | `/api/admin/tooling/skills` | Skill 目录 |
| GET/PUT | `/api/admin/tooling/plugins` | 插件目录（默认与 `praxis-neo` M10 `optionalBundles` 14 项对齐：4 项默认启用 + 10 项出厂长关；支持上传 `.tgz`） |
| POST | `/api/admin/tooling/plugins/upload` | 上传 `.tgz` 插件包（上限 64MB，禁止核心必装包与已退役包） |
| GET | `/api/admin/tooling/plugins/{id}/archive` | 管理员下载已上传插件 `.tgz` |
| POST | `/api/admin/tooling/mcp/{id}/env/{name}/reveal` | 查看已保存环境变量 |
| POST | `/api/admin/tooling/mcp/{id}/headers/{name}/reveal` | 查看已保存 Header 值 |
| GET | `/api/admin/tooling/assignments` | 列出全部非空的部门/成员覆盖 |
| GET/PUT | `/api/admin/tooling/assignments/{scopeType}/{scopeId}` | `scopeType` 为 `DEPARTMENT` 或 `MEMBER` |

PUT assignment 时：`mcp` / `skill` 为 `null` 表示该侧不改；空对象表示清空该侧覆盖。

目录项默认启用状态由 `enabled` 表示。覆盖 JSON：

```json
{ "mcp": { "filesystem": false }, "skill": { "code-review": true } }
```

### 覆盖的生效顺序

未出现的 id 继承上一层，后面的层覆盖前面的层：

1. 组织默认（目录项的 `enabled`）
2. 成员所在部门的各级上级部门，从最上级到直属部门（越近的部门优先）
3. 成员覆盖

也就是说，对某个部门设置的覆盖同样作用于它的所有下级部门，除非下级部门或成员自己另有设置。

### 覆盖的 revision

每个部门/成员的覆盖有自己的 revision，只增不减。清空覆盖不会删除记录，而是保存为空并让 revision 加一，所以拿着旧 revision 的保存请求一定会得到 409。删除部门时，该部门的覆盖一并删除。

### 审计

保存覆盖、查看密钥都会写操作记录。操作记录的对象 ID 是部门/成员 ID 或 MCP ID；查看的是 Header 还是环境变量由操作类型区分，不记录具体字段名。

## 成员端（桌面）

```http
GET /api/member/tooling
Authorization: Bearer <desktop-session>
```

只接受桌面会话。控制台登录会话（包括控制台 Cookie）请求此接口返回 403，避免绕过“查看密钥”的审计拿到明文。

响应只包含对该成员生效的 MCP 与 Skill（`enabled` 恒为 `true`），MCP 的 `env`/`headers` 为解密后的明文，并带：

- `fingerprint`：生效内容的 SHA-256。**桌面端用它判断配置是否变化**——内容变了它一定变，内容没变它一定不变。
- `mcpRevision`、`skillRevision`：两个目录各自的 revision。
- `departmentAssignmentRevision`：成员部门链上各级覆盖的 revision 之和。
- `memberAssignmentRevision`：成员自身覆盖的 revision。

四个 revision 仅供展示与排查，不要用来判断配置是否变化：成员换部门后 `departmentAssignmentRevision` 可能恰好与之前相同。

响应始终 `Cache-Control: no-store`。

桌面 Main 只把该路径加入成员会话白名单，Host 通过本机 authority 拉取，成员 Bearer 不进入渲染进程。登录后按 `fingerprint` 把生效 MCP 写入连接器、把 Markdown Skill 写入本机技能目录；指纹不变则不重装。

## MCP 字段

- `id`：小写字母开头，仅含小写字母、数字、`_`、`-`，最多 64 位
- `transport`: `stdio` | `sse` | `http` | `streamable-http`
- `stdio` 使用 `command` + `args`
- `sse` / `http` / `streamable-http` 使用 `url` + 可选 `headers`
- `env` / `headers`: `{ name, hasValue, value }`；管理端读回时 `value` 为空，成员拉取时为明文；服务端加密存储

## 插件目录边界（对齐 M10 `composition.json`）

- 默认种子仅包含 14 个可选包（4 项默认启用：`dsh-better-sidebar`、`dsh-mnemon`、`dsh-context`、`dsh-session-cleaner`；10 项默认关闭：`workdsh-plugin-experts`、`workdsh-plugin-workbenches`、`@cocofhu/skillhub`、`dshmarket`、`@xmanrui/dsh-im`、`dsh-remotion`、`dsh-comfyui`、`@bittersmilezzz/dsh-asr-voice`、`dsh-free-search`、`dsh-connect-workbuddy`）。
- 核心官方/必装产品/企业运行包（如 `workdsh-plugin-assets`、`workdsh-plugin-official-writing`、`workdsh-plugin-projects`、`workdsh-plugin-connectors`、`workdsh-plugin-skills` 等）及 M7/M9/M10 已退役包（如 `dsh-mineru`、`dsh-vision-plugin`、`dsh-ui-appearance`、`dsh-playwright-browser`、`workdsh-plugin-library`、`workdsh-plugin-knowledge`、`@deepseek-ai/dsh-experimental-auto-review`、`dsh-drawai`）不得编目或上传；老库中遗留的上述内置项在读取时自动清理。

保存时 `value` 留空表示沿用已保存的值。已保存的值按「MCP id + 字段名」匹配，所以修改 MCP id 或字段名后必须重新填写，否则保存返回 400。

## Skill 字段

当前仅支持 `kind=markdown` 的内联正文（`body`）。

## 升级

V011 把 MCP 和 Skill 存在同一张 `organization_tooling_catalog`。当前 V012 会删除这张表，不会把目录搬到拆分后的表。已经执行过该 V012 的库，旧目录无法靠迁移找回，需要从备份恢复或在控制台重新保存。

V015 只处理旧表仍然存在的库：把 `catalog_json` 里的 `mcps` 和 `skills` 写入新表，然后删除旧表。旧表已经不在时，V015 不改数据。

还没执行 V012 的库会先跑当前 V012，旧表会在 V015 之前被删掉。V015 保护的是“V012 已记录、但旧表仍在”的库。已经丢数据的库只能从备份恢复，或在控制台重新保存。

## 边界

- 不写入 `enterprise-connection.praxis`，连接文件仍只含后台地址与证书。
- Agent / MCP / Skill 仍在桌面端执行；本服务只分发配置。
- 授权门控：管理接口需管理员；成员拉取需组织许可证可用（不新增 license feature 位）。
