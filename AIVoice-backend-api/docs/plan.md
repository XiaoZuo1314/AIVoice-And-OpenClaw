全部 plan todos 已完成。收尾情况如下：

## 测试结果

`mvn test` 全量通过（exit code 0），包含：
- `ChatConversationIntegrationTest`（多轮上下文拼装）
- `DeviceProvisioningMultiDeviceIntegrationTest`（一 user 多 device）
- `ApiKeyServiceProvisionIntegrationTest`、`BridgeAuthServiceHelloTest` 等

## 文档同步（v1.9）

已更新 `AIVoice 后端实现说明.md`：
- 文档版本升至 **v1.9**（2026-06-16）
- §2.1 目录树、§2.2 模块依赖（`aivoice-agent` → `aivoice-user`）
- §3.4.6 `ApiKeyAuthFilter` 覆盖 `/api/v1/conversations/**`
- §3.5 新增 `aivoice_conversation` / `aivoice_message` 表 + `bridge_api_key.device_id`
- §4 `aivoice.chat.history.*` / `aivoice.chat.title.*` 配置表
- §6 Chat 请求体示例（`conversationId` / `clientMsgId`）
- §8 阶段五标记为已落地
- §9 changelog 追加 v1.9 条目

## 部署提醒

生产环境升级前需先执行迁移脚本：

`deploy/postgres/migrations/20260616_apikey_device.sql`

再部署新代码。该脚本会把历史 `bridge_api_key` 回填 `device_id` 并加 NOT NULL 约束。

## 一期交付摘要

| 能力        | 说明                                                     |
| ----------- | -------------------------------------------------------- |
| 方案 C      | API Key 绑定 `device_id`，每 device 仅一把 active key    |
| 多轮对话    | DB 持久化 + `ContextWindowAssembler` 拼历史              |
| REST        | `ConversationController` 6 个端点                        |
| Chat 改造   | `conversationId` / `clientMsgId`、SSE 首帧 `event: meta` |
| Bridge 鉴权 | hello 时 token + deviceId 联合校验                       |
| 历史透传    | `TaskChatPayload.history` 经 Relay → Bridge → Gateway    |

可选后续：`ConversationServiceTest` / `MessageServiceTest` 独立单测、OpenResponses `/v1/responses`（二期 backlog）。需要的话我可以接着补。



下面是一份**本地手动测试 v1.9 完成功能**的实操指南，覆盖两块核心能力：**设备级 API Key（方案 C）** 和 **多轮对话持久化**。

---

## 一、你需要准备什么

| 组件                              | 用途                                                        |
| --------------------------------- | ----------------------------------------------------------- |
| JDK 21                            | 编译 / 运行                                                 |
| PostgreSQL 16                     | 持久化（用户、设备、Key、会话、消息）                       |
| OpenClaw Gateway                  | 本机 `127.0.0.1:18789`，提供 LLM                            |
| AIVoice Server (`aivoice-app`)    | 默认 `8080`                                                 |
| AIVoice Bridge (`aivoice-bridge`) | 默认 `relay` 模式下必须在线，才能把 chat 转发到本机 Gateway |

> 如果 8080 已被占用，先停掉旧进程，或设 `$env:SERVER_PORT = "18080"`。

---

## 二、环境初始化（首次）

### 1. 起 PostgreSQL

```powershell
cd d:\project\AIVoiceAndOpenclaw\AIVoice-backend-api\deploy\postgres
echo POSTGRES_PASSWORD=your_strong_pwd > .env
docker compose up -d
```

### 2. 初始化 schema

```powershell
# 全新库：直接执行 schema.sql
psql -h 127.0.0.1 -U aivoice -d aivoice -f d:\project\AIVoiceAndOpenclaw\AIVoice-backend-api\deploy\postgres\schema.sql
```

若是**已有旧库**（v1.7 之前的数据），还需额外执行迁移脚本：

`deploy/postgres/migrations/20260616_apikey_device.sql`

### 3. 本地敏感配置

```powershell
cp aivoice-app\src\main\resources\application-local.yaml.example `
   aivoice-app\src\main\resources\application-local.yaml
```

编辑 `application-local.yaml`，填入：

- `spring.datasource.password`
- `aivoice.auth.jwt.secret`（≥32 字节，可用 `openssl rand -hex 32`）
- `aivoice.auth.admin.password`

### 4. 编译并启动 Server

```powershell
cd d:\project\AIVoiceAndOpenclaw\AIVoice-backend-api

$env:PG_PASSWORD = "your_strong_pwd"

.\mvnw.cmd -DskipTests install

cd aivoice-app
..\mvnw.cmd spring-boot:run
```

成功标志：日志出现 `Tomcat started on port 8080` 和 `Started AiVoiceApplication`。

冒烟检查：

```powershell
curl http://127.0.0.1:8080/actuator/health
Start-Process http://127.0.0.1:8080/swagger-ui.html
```

---

## 三、两种联调模式（选一种）

### 模式 A：完整生产链路（推荐，能测全部 v1.9 功能）

默认配置：`openclaw.transport=relay`，`chat-auth-enabled=true`。

需要：**provision 设备 → 启动 Bridge → 带 `X-Device-Id` 调 chat/conversations**。

### 模式 B：快速调试（跳过设备鉴权，不适合测 Key/多设备）

在启动 Server 前加环境变量：

```powershell
$env:OPENCLAW_TRANSPORT = "http"
$env:OPENCLAW_GATEWAY_TOKEN = "<你的 OpenClaw Gateway Token>"
$env:AIVOICE_CHAT_AUTH_ENABLED = "false"
$env:AIVOICE_RELAY_LEGACY_MODE = "true"
```

此时 chat 可不带 `X-Device-Id`，Bridge 可用 `dev-bridge-token` 连接，但**无法验证设备级 Key 和多设备隔离**。

---

## 四、模式 A 完整手动测试流程

### 步骤 1：管理员登录拿 JWT

```powershell
$login = curl -s -X POST http://127.0.0.1:8080/api/v1/auth/login `
  -H "Content-Type: application/json" `
  -d '{"username":"admin","password":"<你的admin密码>"}' | ConvertFrom-Json

$jwt = $login.accessToken
```

### 步骤 2：设备 provisioning（测设备级 Key）

```powershell
$prov = curl -s -X POST http://127.0.0.1:8080/api/v1/admin/devices/provision `
  -H "Authorization: Bearer $jwt" `
  -H "Content-Type: application/json" `
  -d '{"deviceId":"SN-DEMO-001"}' | ConvertFrom-Json

$apiKey = $prov.apiKey   # ock_xxx，仅此一次返回，务必保存
$userId  = $prov.userId
```

**验证点：**

- 返回 `deviceId`、`userId`、`apiKey`（`ock_` 前缀）
- 再 provision 第二个设备 `SN-DEMO-002`，应得到**不同 userId** 和**独立 apiKey**

**测试 Key 轮换：**

```powershell
# reset：撤销旧 key，发新 key
curl -X POST http://127.0.0.1:8080/api/v1/admin/devices/SN-DEMO-001/reset `
  -H "Authorization: Bearer $jwt"

# revoke：只撤销，不发新 key
curl -X POST http://127.0.0.1:8080/api/v1/admin/devices/SN-DEMO-001/revoke `
  -H "Authorization: Bearer $jwt"
```

### 步骤 3：启动本机 OpenClaw Gateway

确保本机 `http://127.0.0.1:18789` 可访问，并拿到 Gateway Token（`openclaw doctor --generate-gateway-token`）。

### 步骤 4：启动 Bridge（新开一个终端）

```powershell
cd d:\project\AIVoiceAndOpenclaw\AIVoice-backend-api

$env:AIVOICE_RELAY_URL = "ws://127.0.0.1:8080/api/v1/relay/bridge"
$env:AIVOICE_DEVICE_ID = "SN-DEMO-001"
$env:AIVOICE_BRIDGE_TOKEN = $apiKey          # 步骤 2 拿到的 ock_xxx
$env:OPENCLAW_GATEWAY_TOKEN = "<gateway-token>"

cd aivoice-bridge
..\mvnw.cmd spring-boot:run
```

成功标志：Bridge 日志出现 `Bridge hello ok`。

> Chat 接口**不需要** `X-Api-Key`，只需 `X-Device-Id`；API Key 仅用于 Bridge hello 握手。

### 步骤 5：测试多轮对话（核心 v1.9 功能）

#### 5.1 第一轮 chat（自动建会话）

```powershell
$chat1 = curl -s -X POST http://127.0.0.1:8080/api/v1/agents/chat `
  -H "Content-Type: application/json" `
  -H "X-Device-Id: SN-DEMO-001" `
  -d '{"message":"我叫小明，请记住我的名字","clientMsgId":"msg-001"}' | ConvertFrom-Json

$convId = $chat1.conversationId
$chat1.reply
```

**验证点：**

- 响应含 `conversationId`、`assistantMessageId`、`reply`
- 不应再传 `history` 字段（服务端从 DB 拼上下文）

#### 5.2 第二轮 chat（带 conversationId，测上下文记忆）

```powershell
$chat2 = curl -s -X POST http://127.0.0.1:8080/api/v1/agents/chat `
  -H "Content-Type: application/json" `
  -H "X-Device-Id: SN-DEMO-001" `
  -d "{\"message\":\"我刚才说我叫什么？\",\"conversationId\":\"$convId\",\"clientMsgId\":\"msg-002\"}" | ConvertFrom-Json

$chat2.reply
```

**验证点：** 模型应能回答"小明"（说明历史已从 DB 加载并拼入 OpenClaw 请求）。

#### 5.3 测试幂等（clientMsgId 防重试）

用相同 `clientMsgId` 再发一次，应返回已有结果，不重复插入消息。

#### 5.4 SSE 流式 + meta 首帧

```powershell
curl -N -X POST http://127.0.0.1:8080/api/v1/agents/chat/stream `
  -H "Content-Type: application/json" `
  -H "Accept: text/event-stream" `
  -H "X-Device-Id: SN-DEMO-001" `
  -d "{\"message\":\"用三句话介绍自己\",\"conversationId\":\"$convId\"}"
```

**验证点：** 首行应为：

```
event: meta
data: {"conversationId":"...","assistantMessageId":"..."}
```

之后是逐字 `data: ...` 流。

### 步骤 6：测试会话管理 API

所有请求均需 `X-Device-Id: SN-DEMO-001`（与 chat 相同鉴权链）。

```powershell
# 列出会话
curl -s "http://127.0.0.1:8080/api/v1/conversations?page=1&size=20" `
  -H "X-Device-Id: SN-DEMO-001"

# 拉消息历史
curl -s "http://127.0.0.1:8080/api/v1/conversations/$convId/messages?limit=50" `
  -H "X-Device-Id: SN-DEMO-001"

# 手动创建会话
curl -s -X POST http://127.0.0.1:8080/api/v1/conversations `
  -H "Content-Type: application/json" `
  -H "X-Device-Id: SN-DEMO-001" `
  -d '{"title":"测试会话","model":"openclaw"}'

# 改名（可带 expectedVersion 测乐观锁）
curl -s -X PATCH "http://127.0.0.1:8080/api/v1/conversations/$convId" `
  -H "Content-Type: application/json" `
  -H "X-Device-Id: SN-DEMO-001" `
  -d '{"title":"和小明的对话"}'

# 软删除
curl -X DELETE "http://127.0.0.1:8080/api/v1/conversations/$convId" `
  -H "X-Device-Id: SN-DEMO-001"
```

### 步骤 7：数据库直查（可选，最直观）

```sql
-- 设备级 Key：每个 device 最多一把 active key
SELECT device_id, key_prefix, status, created_at
FROM bridge_api_key
WHERE device_id IN ('SN-DEMO-001', 'SN-DEMO-002')
ORDER BY device_id, created_at;

-- 会话与消息
SELECT c.id, c.title, c.device_id, c.status, c.version
FROM aivoice_conversation c
ORDER BY c.created_at DESC
LIMIT 5;

SELECT m.role, m.content, m.status, m.client_msg_id, m.created_at
FROM aivoice_message m
WHERE m.conversation_id = '<你的 conversationId>'
ORDER BY m.created_at;
```

---

## 五、用 Swagger UI 测（更省事）

1. 打开 http://127.0.0.1:8080/swagger-ui.html
2. 先调 `POST /api/v1/auth/login` 拿 token
3. 点右上角 **Authorize**，粘贴 `Bearer <jwt>`
4. 在 **Admin** 分组调 `POST /api/v1/admin/devices/provision`
5. 启动 Bridge 后，在 **Agents** / **Conversations** 分组测试（需在请求里手动加 `X-Device-Id` header）

---

## 六、跑自动化测试（不启服务也能验证逻辑）

```powershell
cd d:\project\AIVoiceAndOpenclaw\AIVoice-backend-api
.\mvnw.cmd test
```

与本次功能直接相关的集成测试：

| 测试类                                         | 验证内容                                        |
| ---------------------------------------------- | ----------------------------------------------- |
| `DeviceProvisioningMultiDeviceIntegrationTest` | 两设备各自独立 active key                       |
| `ApiKeyServiceProvisionIntegrationTest`        | 同 device 重复 provision 只轮换该 device 的 key |
| `ChatConversationIntegrationTest`              | 多轮消息持久化与历史加载                        |
| `ContextWindowAssemblerTest`                   | 历史截断（max-messages / max-prompt-chars）     |

---

## 七、常见错误对照

| 现象                         | 原因                         | 处理                                                |
| ---------------------------- | ---------------------------- | --------------------------------------------------- |
| `400 DEVICE_ID_REQUIRED`     | 缺 `X-Device-Id`             | 加上 header，或设 `AIVOICE_CHAT_AUTH_ENABLED=false` |
| `403 DEVICE_NOT_FOUND`       | 设备未 provision             | 先调 `/api/v1/admin/devices/provision`              |
| `503 BRIDGE_NOT_ONLINE`      | Bridge 未连接                | 启动 Bridge，确认 `deviceId` 与 `X-Device-Id` 一致  |
| `502` OpenClaw 错误          | Gateway 不可达 / token 错    | 检查 `127.0.0.1:18789` 和 `OPENCLAW_GATEWAY_TOKEN`  |
| Swagger 500                  | 子模块 pom 改了没 install    | 先 `.\mvnw.cmd -DskipTests install` 再启动          |
| Bridge hello `INVALID_TOKEN` | apiKey 错或已被 revoke/reset | 重新 provision 拿新 key                             |

---

## 八、建议的测试顺序（ checklist）

1. `actuator/health` 全绿
2. Admin login → provision 两个 device → 确认各自独立 `ock_` key
3. reset / revoke 测 Key 生命周期
4. Bridge hello 成功
5. 第一轮 chat 拿到 `conversationId`
6. 第二轮 chat 验证上下文记忆
7. SSE stream 看到 `event: meta`
8. `GET /conversations` 和 `GET /conversations/{id}/messages` 与 DB 一致
9. `clientMsgId` 幂等重试不重复落库

---

如果你希望我在 Agent 模式下**直接帮你起 PG、编译、启动 app 和 bridge 并跑一遍冒烟脚本**，可以切到 Agent 模式说一声。当前是 Ask 模式，我只能提供操作指引。