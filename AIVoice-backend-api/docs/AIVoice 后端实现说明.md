# AIVoice 后端实现说明

## 文档信息

| 项目         | 内容                                              |
| ------------ | ------------------------------------------------- |
| **文档名称** | AIVoice 后端实现说明                              |
| **版本**     | v2.1                                              |
| **最后更新** | 2026-06-17                                        |
| **作者**     | cloudzao                                          |
| **对应阶段** | MVP - 阶段一/二/三：Spring Boot ↔ Relay ↔ 本地 OpenClaw + JWT 鉴权全链路 |
| **配套文档** | [YoooClaw C·ONE 仿制产品架构设计文档.md](YoooClaw%20C·ONE%20仿制产品架构设计文档.md) |

---

## 1. 项目概览

本项目是 [YoooClaw C·ONE 仿制产品架构设计文档.md](YoooClaw%20C·ONE%20仿制产品架构设计文档.md) 第 4.2 节"通用 Agent 调用（同步）"链路的 Java 后端实现。当前阶段聚焦：

- **目标**：打通 `客户端 → Spring Boot 业务后端 → 用户本机 Bridge → 本地 OpenClaw Gateway → LLM` 全链路
- **范围**：MVP 阶段一/二/三 —— 已落地：同步 + SSE 流式对话、Relay + Bridge 反向连接、设备 provisioning + API Key 鉴权、管理端 JWT 鉴权、PostgreSQL 持久化、Bridge 一键安装脚本
- **技术栈**：Java 21 + Spring Boot 3.5.15 + Spring Security 6 + MyBatis-Plus 3.5.9 + PostgreSQL 16 + JJWT 0.12.6 + springdoc-openapi 2.8.17 + Maven 多模块 + Lombok

### 1.1 链路示意（v2.0 隐私优先）

```mermaid
flowchart TB
    subgraph app [App 本地]
        LocalMsg["消息正文 SQLite/MMKV"]
    end
    subgraph cloud [AIVoice 云 PG]
        Conv["aivoice_conversation\n元数据 + openclaw_session_key"]
        Turn["aivoice_chat_turn\n仅 usage，无 content"]
    end
    subgraph local [用户本机]
        Bridge["AIVoice Bridge"]
        OC["OpenClaw Gateway\nsession 历史 + agent 记忆"]
    end

    App -->|"POST /chat message+conversationId"| cloud
    cloud --> Conv
    cloud -->|"user=sessionKey, 仅当前句"| Bridge
    Bridge --> OC
    OC -->|"reply + usage"| cloud
    cloud -->|"reply 透传 + usage 落库"| App
    App --> LocalMsg
    cloud --> Turn
```

**隐私边界（v2.0）**

- 云 **不持久化** 聊天正文；`aivoice_chat_turn` 仅存 Token 明细与状态元数据
- 多轮上下文由 **OpenClaw 本机 session**（`openclaw_session_key = aivoice:conv:{conversationId}`，请求体 `user` 字段）维护
- 请求仍 **经云 Relay 内存中转**，不是端到端加密

**传输链路（不变）**

```mermaid
flowchart LR
    App["App / curl<br/>X-Device-Id: SN-xxx"]
    Server["AIVoice Server<br/>Spring Boot"]
    Bridge2["AIVoice Bridge<br/>用户本机"]
    Gateway["OpenClaw Gateway<br/>127.0.0.1:18789"]
    PG[("PostgreSQL")]

    App -->|"POST /api/v1/agents/chat(/stream)"| Server
    Server --> PG
    Server <-->|"WebSocket /api/v1/relay/bridge"| Bridge2
    Bridge2 -->|"HTTP /v1/chat/completions"| Gateway
```

> 项目已接入 **springdoc-openapi 2.8.17**，所有对外 REST 接口的最新协议可在应用启动后通过
> `http://127.0.0.1:8080/swagger-ui.html` 在线查阅，无需依赖本文档手动维护。
> 详见 [§ 6.1 在线 OpenAPI 文档（Swagger UI）](#61-在线-openapi-文档swagger-ui)。
>
> **多模块依赖管理铁律**：每次修改任意子模块的 `pom.xml`（新增/删除依赖、升级版本号）后，
> **必须在仓库根目录执行 `./mvnw -DskipTests install` 一次**，把最新 pom 写入本地 `~/.m2` 仓库。
> 否则用 `cd aivoice-app && ./mvnw spring-boot:run` 启动时，maven 会从本地仓库拉**陈旧的子模块 pom**，
> 导致新加的依赖不进 classpath，运行期端点会以 `NoResourceFoundException` 形式 500（启动日志却干净无报错），
> 排查极其费时。CI 与本地启动脚本应固定走 `mvn install` → `mvn spring-boot:run` 这条流水线。

---

## 2. 多模块结构

项目采用 Maven 多模块（parent + 6 children）组织，强制业务边界清晰、避免后期单模块臃肿。

### 2.1 目录树

```
AIVoice-backend-api/
├── pom.xml                          # 父 POM（packaging=pom，统一管理子模块与依赖版本）
├── aivoice-common/                  # 公共基础设施（无业务依赖）
│   └── src/main/java/com/cloudzao/aivoice/common/
│       ├── config/                  # OpenClaw / CORS / OpenAPI 配置 + RestClient Bean
│       ├── context/                 # BridgeRoutingContext（ThreadLocal：userId + bridgeId）
│       └── exception/               # OpenClawException + GlobalExceptionHandler（RFC 7807）
├── aivoice-user/                    # 用户 / API Key / 设备 / JWT 鉴权域
│   └── src/main/java/com/cloudzao/aivoice/user/
│       ├── auth/                    # JwtTokenService / JwtAuthenticationFilter / Problem* 401/403
│       ├── config/                  # UserAutoConfiguration（@MapperScan） + UserAuthProperties
│       ├── controller/              # AuthController + AdminBridgeKeyController + ConversationController + DTO
│       ├── domain/                  # ApiKeyStatus / DeviceStatus / ConversationStatus / MessageStatus
│       ├── entity/                  # AivoiceUser / BridgeApiKey / BridgeDevice / AivoiceConversation / AivoiceMessage
│       ├── filter/                  # ApiKeyAuthFilter（chat + conversations 端 X-Device-Id 守门 + 在线检测）
│       ├── mapper/                  # 5 个 BaseMapper
│       ├── service/                 # ApiKeyService / BridgeAuthService / BridgeDeviceService / ConversationService / ChatTurnService / UsageAggregationService / ApiKeyHasher / DeviceOnlineChecker
│       └── typehandler/             # UuidTypeHandler（PG uuid ↔ java.util.UUID）
├── aivoice-relay/                   # Relay WS Hub（云上服务端，与 aivoice-app 同 JVM）
│   └── src/main/java/com/cloudzao/aivoice/relay/
│       ├── config/                  # RelayAutoConfiguration / RelayProperties / RelayWebSocketConfig
│       ├── filter/                  # LegacyChatRoutingFilter（chat-auth 关闭时兜底路由）
│       ├── gateway/                 # GatewayHttpClient / SseStreamReader / Chat DTO（Bridge 侧复用）
│       ├── handler/                 # RelayWebSocketHandler（hello / ping / 任务路由）
│       ├── health/                  # RelayHealthIndicator（Actuator 子项 relay）
│       ├── protocol/                # BridgeMessage* + Task* + TokenUsagePayload + RelayMessageCodec
│       ├── service/                 # RelayTaskDispatcher / RelayHeartbeatService / RelayDeviceOnlineChecker
│       └── session/                 # BridgeSession + BridgeSessionRegistry
├── aivoice-agent/                   # 聊天 / LLM / OpenClaw 客户端
│   └── src/main/java/com/cloudzao/aivoice/agent/
│       ├── config/                  # AsyncConfig（chatStreamExecutor 线程池）
│       ├── controller/              # ChatController + ConversationController（在 user 模块）+ 对外 ChatRequest/ChatResponse
│       ├── health/                  # OpenClawHealthIndicator（http/relay 双模式）
│       ├── llm/                     # OpenClawClient + OpenClawHttpClient + OpenClawRelayClient + DTO
│       └── service/                 # ChatService / ConversationTitleService
├── aivoice-bridge/                  # 本地 Bridge 独立可执行 jar（部署在用户电脑）
│   └── src/main/java/com/cloudzao/aivoice/bridge/
│       ├── BridgeApplication.java   # web-application-type=none 的纯 worker
│       ├── client/                  # BridgeConnectionManager（出站 wss + 重连 + 心跳）
│       ├── config/                  # BridgeAutoConfiguration / BridgeProperties / BridgeIdResolver / BridgeConfigLoader
│       ├── handler/                 # BridgeTaskHandler（串行 single-thread executor）
│       └── service/                 # LocalGatewayClient（HTTP loopback → OpenClaw Gateway）
├── aivoice-app/                     # Spring Boot 启动聚合模块
│   └── src/main/java/com/cloudzao/aivoice/
│       ├── AiVoiceApplication.java  # 启动类（exclude=UserDetailsServiceAutoConfiguration）
│       └── config/                  # SecurityConfig（双 SecurityFilterChain）+ BridgeStaticResourceConfig
├── deploy/                          # 一键部署脚本与模板
│   ├── postgres/schema.sql          # PostgreSQL schema（人工执行，应用不做自动迁移）
│   ├── postgres/docker-compose.yml  # 本地起 PG 16
│   ├── server/env.example           # 云端服务器 env.sh 模板
│   ├── bridge/install.sh / .ps1     # 用户本机一键安装 Bridge
│   ├── artifacts/bridge/            # 待上传到云端 /static/bridge/ 的安装脚本与 jar
│   └── package.sh / .ps1            # 本地打包 → artifacts
└── docs/                            # 设计与实现文档
```

### 2.2 模块依赖关系

```mermaid
flowchart BT
    common["aivoice-common<br/>config / context / exception"]
    user["aivoice-user<br/>JWT / API Key / Provisioning"]
    relay["aivoice-relay<br/>WS Hub / Dispatcher / Heartbeat"]
    agent["aivoice-agent<br/>Chat / OpenClaw client"]
    bridge["aivoice-bridge<br/>独立 jar"]
    app["aivoice-app<br/>启动 + Security 聚合"]

    user --> common
    relay --> common
    relay --> user
    agent --> common
    agent --> relay
    agent --> user
    bridge --> relay
    app --> user
    app --> agent
```

| 模块 | 依赖 | 主要职责 |
| --- | --- | --- |
| [aivoice-common](../aivoice-common) | 无内部依赖 | 配置类、`BridgeRoutingContext`、`OpenClawException`、`GlobalExceptionHandler`、`OpenApiConfig`、`CorsConfig`、`RestClient` Bean |
| [aivoice-user](../aivoice-user) | common | JWT 签发/解析、Spring Security 401/403 problem+json、API Key 哈希 + 签发、设备绑定、Chat 端 `X-Device-Id` 守门 + 在线检测、Admin 接口 |
| [aivoice-relay](../aivoice-relay) | common + user | WebSocket Hub、`RelayTaskDispatcher`、`RelayHeartbeatService`、`RelayDeviceOnlineChecker`、`LegacyChatRoutingFilter`、`GatewayHttpClient`、Bridge 协议 v1 编解码 |
| [aivoice-agent](../aivoice-agent) | common + relay + user | 聊天 API、`ChatService`（隐私优先 + 流式）、`UsageController`、`OpenClawHttpClient` / `OpenClawRelayClient`、健康探活、流式线程池 |
| [aivoice-bridge](../aivoice-bridge) | relay | 本地出站 WS 客户端 + 自动重连 + 心跳；HTTP loopback 调本机 OpenClaw Gateway；支持 `LOCALAPPDATA/AIVoice/bridge/config.json` |
| [aivoice-app](../aivoice-app) | user + agent | Spring Boot 启动入口；`SecurityConfig` 双 FilterChain（admin = JWT，其余 permitAll）；Bridge 安装包静态目录映射 |

> **关键调整**：`aivoice-relay` 现在显式依赖 `aivoice-user`，因为 `RelayWebSocketHandler` 在收到 `bridge.hello`
> 时需要走 `BridgeAuthService.authenticateHello(...)` 校验 API Key 并绑定设备。
> 这是 v1.7 相对 v1.5 的主要依赖变更。

### 2.3 为什么这样拆

- **aivoice-common** 不能依赖任何业务模块，反过来所有业务模块依赖它，保证基础设施单向沉降
- **aivoice-app** 不写任何业务代码，仅做 main + yaml + Bean 聚合（含 `SecurityConfig` 与 Bridge 安装包静态目录映射），便于将来拆分成微服务时按模块独立部署
- **aivoice-user** 是鉴权与持久化中心：JWT / API Key / Provisioning / 设备表都集中在这里，其他模块通过 `BridgeAuthService` / `DeviceOnlineChecker` 等接口访问，不直接操作 mapper
- **springdoc-openapi 依赖与 `OpenApiConfig` 沉到 `aivoice-common`** —— 任何业务模块加了 `@RestController` 都自动出现在 Swagger UI 中
- 新业务域（如 billing / task）只需新增子模块，根 POM 加一行 `<module>`，零侵入

### 2.4 架构 2：Relay + Bridge（云上服务端转发到用户本机 OpenClaw）

当 AIVoice Server 部署在公网（如阿里云 `18080`），而 OpenClaw Gateway 必须运行在用户本机 `127.0.0.1:18789` 时，采用**飞书式长连接**：本地 Bridge **主动** `wss` 出站连云上 Relay，**不是**公网 Java 直连本地 Gateway，也**不需要** SSH / Tailscale。

#### 拓扑

```mermaid
flowchart LR
    subgraph cloud [阿里云 ECS]
        SB["AIVoice :18080"]
        Relay["Relay WS Hub<br/>/api/v1/relay/bridge"]
        PG[("PostgreSQL")]
    end
    subgraph local [用户本机]
        Bridge["Bridge<br/>常驻进程"]
        GW["OpenClaw Gateway<br/>127.0.0.1:18789"]
    end
    Client["App / Python"] -->|"POST /api/v1/agents/chat<br/>X-Device-Id"| SB
    SB -->|"SELECT bridge_device<br/>WHERE device_id=?"| PG
    SB -->|"同 JVM RelayTaskDispatcher<br/>按 bridgeId=deviceId 路由"| Relay
    Bridge -->|"主动 wss 出站<br/>hello: apiKey + deviceId"| Relay
    Bridge -->|"HTTP loopback"| GW
```

要点：

- 公网 `wss://` 指向 **AIVoice Relay**（`/api/v1/relay/bridge`），**不是** OpenClaw Gateway
- 本地 Gateway 保持 `gateway.bind=loopback`，仅 Bridge 通过 HTTP 访问
- `ChatController` / `ChatService` 对外 API **不变**；通过 `openclaw.transport` 切换实现
- **路由键**：客户端请求头 `X-Device-Id` = Bridge hello 时上报的 `bridgeId` = `bridge_device.device_id`，三者必须一致才能命中

#### 传输模式

| `openclaw.transport` | 客户端实现 | 适用场景 |
| --- | --- | --- |
| `http` | `OpenClawHttpClient` | 本地开发，AIVoice 与 Gateway 同机或内网可达 |
| `relay`（默认） | `OpenClawRelayClient` | **生产主场景**：云上 AIVoice + 用户本机 Bridge + 本机 Gateway |

> `application.yaml` 默认 `transport=relay`，因为生产部署是主战场；本地直连调试时设 `OPENCLAW_TRANSPORT=http`。

#### Relay ↔ Bridge 协议（v1）

统一 JSON 帧（[RelayMessageCodec](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/protocol/RelayMessageCodec.java)）：

```json
{ "type": "bridge.hello", "id": "<optional>", "ts": 1718000000000, "payload": { ... } }
```

| `type`（wireName） | 方向 | 关键 payload 字段 |
| --- | --- | --- |
| `bridge.hello` | B→R | `bridgeId, token, platform, bridgeVersion, localGatewayUrl, capabilities` |
| `bridge.hello.ok` | R→B | `sessionId, serverTime, heartbeatIntervalSec, maxTaskTimeoutSec` |
| `bridge.hello.reject` | R→B | `reason` ∈ {`INVALID_TOKEN`, `INVALID_DEVICE_ID`, `DEVICE_BOUND_TO_OTHER_USER`, `DEVICE_ID_REQUIRED`} |
| `ping` / `pong` | 双向 | 保活；**服务端主动 ping**（`RelayHeartbeatService` 按 `heartbeat-interval` 周期触发），Bridge 收到 ping 回 pong；同时 Bridge 也按服务端返回的间隔自发 ping。任一侧若 2× 间隔内未收到 pong，关闭会话。 |
| `task.chat` | R→B | `taskId, stream, message, model, systemPrompt, temperature, deadlineMs` |
| `task.chunk` | B→R | `taskId, delta`（流式增量文本） |
| `task.result` | B→R | `taskId, model, reply, usage{promptTokens,completionTokens,totalTokens}` |
| `task.done` | B→R | `taskId, model, usage`（流式结束哨兵） |
| `task.error` | B→R | `taskId, code, message, upstreamStatus, upstreamBody` |
| `task.models` / `task.models.result` | R↔B | 探活：透传 `/v1/models` 原始 JSON |

**鉴权流程**（[BridgeAuthService](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/BridgeAuthService.java)）：

1. Bridge 连上 WS → 立刻发 `bridge.hello`（带 `apiKey` 作为 `token` 字段，`bridgeId` 即外部 deviceId）
2. Relay 端 `RelayWebSocketHandler.handleHello`：
   - 若 `aivoice.user.relay-legacy-mode=true` 且 token == `legacy-bridge-token`：临时签发 LEGACY_USER_ID（`00000000-0000-0000-0000-000000000001`），跳过设备表校验（内测兜底）
   - 否则走 `ApiKeyService.resolveUserId(apiKey)` 查 `bridge_api_key.key_hash`（SHA-256），命中拿到 `userId`
   - `BridgeDeviceService.bindOnHello(userId, deviceId)` 必须命中 `bridge_device.device_id`，且 user_id 匹配（不允许设备被绑到其它 user），刷新 `last_seen_at`
3. 成功 → 回 `bridge.hello.ok`，注册到 `BridgeSessionRegistry`（同 `bridgeId` 新连接顶替旧连接）
4. 失败 → 回 `bridge.hello.reject` + 关闭 WS（POLICY_VIOLATION）

**任务路由流程**（生产路径）：

1. App `POST /api/v1/agents/chat` 携带 `X-Device-Id: SN-xxx`
2. [ApiKeyAuthFilter](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/filter/ApiKeyAuthFilter.java) 校验：
   - 缺 header → `400 DEVICE_ID_REQUIRED`
   - 设备表无该 deviceId 或 status≠active → `403 DEVICE_NOT_FOUND`
   - `DeviceOnlineChecker.isDeviceOnline(deviceId)` 为 false（即 Bridge 未连接）→ `503 BRIDGE_NOT_ONLINE`
   - 通过 → 将 `userId + bridgeId(=deviceId)` 写入 `BridgeRoutingContext`（ThreadLocal）
3. `ChatController` → `ChatService` → `OpenClawRelayClient.chatCompletion(...)`
4. `OpenClawRelayClient` 从 `BridgeRoutingContext` 读 `bridgeId`，调 `RelayTaskDispatcher.dispatchChatSync(bridgeId, ...)`
5. Dispatcher 按 `bridgeId` 在 `BridgeSessionRegistry` 找会话，发 `task.chat`，`CompletableFuture` 等 `task.result` / `task.error`
6. 流式路径同理，`ChatController.chatStream` 提交到 `chatStreamExecutor` 时**显式把 ThreadLocal 传给异步线程**（ThreadLocal 不跨线程，需手动 `BridgeRoutingContext.set(...)`）

> **MVP 约束**：单 user 单 Bridge；超时由 `aivoice.relay.task-timeout` / `stream-timeout` 控制；Bridge 内部串行任务队列（单线程 executor）。

#### 部署步骤

详见 [§ 5.2 启动命令清单](#52-启动命令清单) 与 [§ 5.4 云端服务器部署](#54-云端服务器部署)。

#### 健康检查

- [RelayHealthIndicator](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/health/RelayHealthIndicator.java)（Actuator 子项 `relay`）：检查 `BridgeSessionRegistry.authenticatedSessions()`；返回 `bridgeConnected`、`onlineBridgeCount`、`bridgeId`、`sessionId`、`lastPongAt`
- [OpenClawHealthIndicator](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/health/OpenClawHealthIndicator.java)（子项 `openclaw`）：
  - `transport=http`：直接 `GET /v1/models` 探活
  - `transport=relay`：先看 session 是否在线 → 取第一个 session 设置 `BridgeRoutingContext` → 通过 Relay 跑 `task.models` 探活；details 含 `transport=relay`、`onlineBridgeCount`、`latencyMs`

---

## 3. 核心代码逻辑

### 3.1 OpenClaw 客户端层（aivoice-agent/llm）

#### OpenClawClient 接口

定义 OpenClaw 网关访问能力，便于切换 HTTP 直连与 Relay 转发两种传输模式。

`OpenClawHttpClient`（`transport=http`）通过 `RestClient` 直连 Gateway；`OpenClawRelayClient`（`transport=relay`，**默认**）经同 JVM 的 `RelayTaskDispatcher` 将任务转发到已连接的 Bridge。两者均实现 `OpenClawClient` 接口的 3 个方法：

```java
ChatCompletionResponse chatCompletion(ChatCompletionRequest request);
void chatCompletionStream(ChatCompletionRequest req,
                          Consumer<String> onContent,
                          Consumer<TokenUsageDetail> onUsage,
                          Runnable onComplete,
                          Consumer<Throwable> onError);
String listModelsRaw();
```

#### OpenClawHttpClient 实现要点

[aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/OpenClawHttpClient.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/OpenClawHttpClient.java) 关键设计：

1. **复用** `aivoice-common` 提供的 `RestClient` Bean，已预绑定 `Bearer Token` 与超时
2. **错误统一收敛**：所有上游非 2xx 通过 `.onStatus()` 拦截，包装为 `OpenClawException`
3. **网络异常映射**：`ResourceAccessException`（连接拒绝/超时）人为映射为 `status=503` 的 `OpenClawException`
4. **可观测性**：成功路径以 INFO 级别打印 `model / latencyMs / inputTokens / outputTokens / totalTokens`
5. **流式末帧 usage**：解析 SSE 末 chunk 的 `usage` 字段，经 `onUsage` 回调传出（v2.0 修复同步有 usage、流式全 null 的断链）
6. **流式吸收 `[DONE]` 哨兵**：上游 SSE 末尾的 `data: [DONE]` 在 client 内部消费，**不会**透传给调用方

#### OpenClawRelayClient 实现要点

[OpenClawRelayClient.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/OpenClawRelayClient.java)：

```java
private String requireBridgeId() {
    String bridgeId = BridgeRoutingContext.getBridgeId();
    if (!StringUtils.hasText(bridgeId)) {
        throw new OpenClawException(400, "BRIDGE_ID_REQUIRED");
    }
    return bridgeId;
}
```

- 从 `BridgeRoutingContext`（ThreadLocal）读 `bridgeId`，由前置 Filter（`ApiKeyAuthFilter` 或 `LegacyChatRoutingFilter`）写入
- 把 `ChatCompletionRequest` 拆解为 `(model, systemPrompt, userMessage, temperature, user=openclawSessionKey)`，交给 `RelayTaskDispatcher.dispatchChat[Sync|Stream](...)`
- `TaskChatPayload.openclawSessionKey` 透传 Bridge；`history` 固定空列表（协议兼容，上下文由 OpenClaw session 维护）
- 返回的 `TaskResultPayload` / 流式 `task.done` 再拼回 `ChatCompletionResponse`，对 `ChatService` 完全透明

#### LLM 协议 DTO（OpenAI 兼容）

| DTO | 文件 | 用途 |
| --- | --- | --- |
| `ChatMessage` | [ChatMessage.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/dto/ChatMessage.java) | role + content，提供 `system()`/`user()`/`assistant()` 工厂方法 |
| `ChatCompletionRequest` | [ChatCompletionRequest.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/dto/ChatCompletionRequest.java) | 请求体；`user` 字段承载 OpenClaw session key |
| `ChatCompletionResponse` | [ChatCompletionResponse.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/dto/ChatCompletionResponse.java) | 响应体，提供 `firstContent()` / `normalizedUsage()` |
| `Usage` | [Usage.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/dto/Usage.java) | v2.0 六项归一化用量（input/output/cacheRead/cacheWrite/total） |
| `TokenUsageDetail` | [TokenUsageDetail.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/usage/TokenUsageDetail.java) | 含 `estimatedCostUsd` 的完整用量明细 |

### 3.2 业务编排层（aivoice-agent/service）

[ChatService.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/service/ChatService.java) 不感知 HTTP 协议，提供同步与流式两条路径（v2.0 隐私优先流程）：

| 路径 | 入口 | 上游调用 | 输出 |
| --- | --- | --- | --- |
| 同步 | `chat(ChatRequest)` | `OpenClawClient.chatCompletion(...)` | `ChatResponse`（含 reply + 6 项 usage + turnId） |
| 流式 | `chatStream(ChatRequest, SseEmitter)` | `OpenClawClient.chatCompletionStream(..., onUsage)` | SSE meta + 纯文本 chunk；末帧 usage 落库 |

`prepareChat` 核心步骤（v2.0）：

1. `resolveConversation` → 确保 `openclaw_session_key` 存在（创建时写入 `aivoice:conv:{id}`）
2. `clientMsgId` 幂等：已有 `done` turn → 返回 `turnId` + usage（reply 不存云，App 本地应有）
3. `ChatTurnService.createPlaceholder` → status=generating
4. 上游请求：`user=sessionKey`，`messages=[system?, 当前 user 句]`（**不传 DB 历史**）
5. 收到 reply 透传 App；`UsageCostCalculator` 算费后 `finishTurn` 写 6 项 token + `estimatedCostUsd`

**已删除**：`MessageService` / `ContextWindowAssembler` / `GET .../messages` 历史端点。

流式路径的关键约束：**任何异常都不能从 `chatStream` 签名抛出**，因为响应头此时通常已经发出，再走 `GlobalExceptionHandler` 已无意义；统一经 **`event: error`** 帧下发 `ApiResponse` JSON 后 `emitter.complete()`，避免异步线程未捕获异常。

### 3.3 REST 接口层（aivoice-agent/controller）

[ChatController.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/controller/ChatController.java) 暴露 2 个端点，均极薄，仅做"参数校验 + 委托 Service"：

| 端点 | 方法 | 媒体类型 | 用途 |
| --- | --- | --- | --- |
| `/chat` | `POST` | `application/json` | 同步问答 |
| `/chat/stream` | `POST` | `text/event-stream` | SSE 流式问答（Python ASR 等中间服务消费） |

**关键设计点**：

- `chatStreamExecutor`（[AsyncConfig.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/config/AsyncConfig.java) 中定义的 `ThreadPoolTaskExecutor`，core=4 / max=16 / queue=64）专门承接流式任务，让 Tomcat 工作线程在创建 emitter 后立刻释放
- 5 分钟空闲超时（`STREAM_EMITTER_TIMEOUT_MS`）覆盖最长上游推理；客户端断开时 `onError` 仅打 INFO 日志，不抛异常
- 上游 OpenClaw 协议尾部的 `data: [DONE]` 哨兵在 [OpenClawHttpClient.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/OpenClawHttpClient.java) 与 [GatewaySseStreamReader.java](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/gateway/GatewaySseStreamReader.java) 内被吸收，**不会透传**给客户端；服务端解析 chunk JSON 后只下发 `choices[0].delta.content` 纯文本
- **ThreadLocal 跨线程传递**：流式路径将 `chatService.chatStream(...)` submit 到 `chatStreamExecutor` 前，先从当前 Tomcat 线程读 `BridgeRoutingContext.getUserId() / getBridgeId()`，在异步任务体内重新 `BridgeRoutingContext.set(userId, bridgeId)`，否则 `OpenClawRelayClient.requireBridgeId()` 会拿不到上下文报 400

```java
UUID userId = BridgeRoutingContext.getUserId();
String bridgeId = BridgeRoutingContext.getBridgeId();
chatStreamExecutor.execute(() -> {
    try {
        if (bridgeId != null) {
            BridgeRoutingContext.set(userId, bridgeId);
        }
        chatService.chatStream(request, emitter);
    } finally {
        BridgeRoutingContext.clear();
    }
});
```

**对外 DTO 与上游协议 DTO 解耦**：

- 对外：[ChatRequest.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/controller/dto/ChatRequest.java) / [ChatResponse.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/controller/dto/ChatResponse.java)
- 对上游：[ChatCompletionRequest.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/dto/ChatCompletionRequest.java) / [ChatCompletionResponse.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/llm/dto/ChatCompletionResponse.java)

OpenClaw 协议变化时，对外 DTO 保持稳定，调用方无感知。

### 3.4 鉴权层（aivoice-user）

v1.7 的**最大变化**：`aivoice-user` 从空壳模块演化为完整的鉴权与持久化中心。

#### 3.4.1 双 SecurityFilterChain

[SecurityConfig.java](../aivoice-app/src/main/java/com/cloudzao/aivoice/config/SecurityConfig.java) 注册两条独立的链：

| Chain | securityMatcher | 鉴权策略 | 失败响应 |
| --- | --- | --- | --- |
| `adminChain`（@Order(1)） | `/api/v1/admin/**` | Bearer JWT 强制；`JwtAuthenticationFilter` 写入 `SecurityContext` | `ProblemAuthenticationEntryPoint` → 401 problem+json；`ProblemAccessDeniedHandler` → 403 problem+json |
| `defaultChain`（@Order(2)） | 其余所有 | `permitAll`，由 `ApiKeyAuthFilter`（chat）或业务自行守门 | 由业务层决定 |

两条链均 `STATELESS`、关闭 CSRF / formLogin / httpBasic / logout，并在 admin 链内通过 `addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)` 插入 JWT 解析。

**关键细节**：通过额外注册 `FilterRegistrationBean<JwtAuthenticationFilter>` 并 `setEnabled(false)`，阻止 Spring Boot 把 `@Component` 标注的 `JwtAuthenticationFilter` 作为顶层 servlet filter 在 `/*` 上重复自动注册（它只应该在 admin 链中通过 `addFilterBefore` 起作用）。

`AiVoiceApplication` 同时 `exclude=UserDetailsServiceAutoConfiguration.class`，避免 Spring Security 启动时生成无用的 InMemoryUserDetailsManager 与随机密码日志。

#### 3.4.2 JWT 签发与解析

[JwtTokenService.java](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/auth/JwtTokenService.java)（基于 [JJWT 0.12.6](https://github.com/jwtk/jjwt)）：

- HS256 单密钥；`aivoice.auth.jwt.secret` 必须 ≥ 32 bytes（UTF-8），**否则构造期 fail-fast 抛 `IllegalStateException`**
- `issue(subject, roles)`：subject 一般为 username，roles 写入 `roles` claim；默认 `expiration=24h`，可由 `aivoice.auth.jwt.expiration` 覆盖
- `parse(token)`：内部 parser `requireIssuer(issuer)`，签名/issuer/过期任一不通过抛 `JwtAuthException("INVALID_TOKEN", ...)`，由上层转 401 problem+json

[JwtAuthenticationFilter.java](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/auth/JwtAuthenticationFilter.java)：

- 仅当 `Authorization: Bearer <jwt>` 存在时解析；缺 header 直接 `chain.doFilter`（让后续 `authorizeHttpRequests` 决定拦不拦）
- 解析成功 → `UsernamePasswordAuthenticationToken(subject, null, ["ROLE_"+role...])` 写入 `SecurityContextHolder`
- 解析失败 → 委托 `ProblemAuthenticationEntryPoint.commence(...)` 输出 401 problem+json，**不抛异常**

#### 3.4.3 Admin 登录与 Provisioning 接口

| 端点 | 方法 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| `/api/v1/auth/login` | POST | 公开 | 校验 `{username, password}` 与 `aivoice.auth.admin.*` 配置；通过 → 返回 `{tokenType:"Bearer", accessToken, expiresIn}` |
| `/api/v1/admin/bridge-keys` | POST | Bearer JWT | 创建用户并签发新 API Key（事务）；返回 `{userId, apiKey, keyPrefix, createdAt}`，**apiKey 仅此一次返回**，后续只能 reset |
| `/api/v1/admin/bridge-keys/{userId}/reset` | POST | Bearer JWT | 撤销用户名下所有 `active` key，签发新 key |
| `/api/v1/admin/devices/provision` | POST | Bearer JWT | 按外部 `deviceId`（如出厂 SN）幂等配发：不存在则创建 user + bridge_device 行；存在则复用 user，更新 `last_seen_at`；**每次都撤旧签新 key** |

[AuthController](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/controller/AuthController.java) 使用 `MessageDigest.isEqual(...)` 比对密码做**常时比较**，防时序攻击。

[AdminBridgeKeyController](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/controller/AdminBridgeKeyController.java) 用 `@SecurityRequirement(name = "bearerAuth")` 在 Swagger UI 标注鉴权要求。

#### 3.4.4 ApiKeyService —— API Key 与设备 provisioning

[ApiKeyService.java](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/ApiKeyService.java)：

- **生成规则**：`ock_` 前缀 + 32 字节 `SecureRandom` → base64url（不带 padding），总长 ~47 字符
- **持久化**：表里只存 `key_hash = SHA-256(key).hex()`（64 位 hex）+ `key_prefix = key[0..12]`（用于日志脱敏与管理后台展示），**永不存明文**
- **provisionDevice(deviceId)**：
  - 若 `bridge_device.device_id` 已存在 → 复用 `userId`，刷新 `last_seen_at`
  - 否则 → 新建 `aivoice_user(display_name="device-{deviceId}")` + `bridge_device(deviceId, status=active)`
  - 撤销该 user 名下所有 `status=active` 的 key（设 `revoked_at=now()`），签发并返回新 key

[ApiKeyHasher.java](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/ApiKeyHasher.java) 是无状态工具类，仅 SHA-256 + HexFormat。

#### 3.4.5 BridgeAuthService —— Bridge hello 鉴权

[BridgeAuthService.authenticateHello(token, deviceId)](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/BridgeAuthService.java)：

1. token / deviceId 任一为空 → `INVALID_TOKEN`
2. 若 `aivoice.user.relay-legacy-mode=true` 且 token == `legacy-bridge-token`（默认 `dev-bridge-token`）→ 返回 `OK(LEGACY_USER_ID, deviceId)`，跳过设备表（**内测过渡专用**，上线必须置 `false`）
3. 否则 `ApiKeyService.resolveUserId(apiKey)` 查 `bridge_api_key.key_hash`，缺失 → `INVALID_TOKEN`
4. `BridgeDeviceService.bindOnHello(userId, deviceId)`：
   - 设备不存在 → `INVALID_DEVICE_ID`
   - 设备已绑到其它 user → `DEVICE_BOUND_TO_OTHER_USER`
   - 通过 → 自动将 `status=revoked` 转回 `active`，刷新 `last_seen_at`

#### 3.4.6 ApiKeyAuthFilter —— Chat 端 X-Device-Id 守门

[ApiKeyAuthFilter.java](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/filter/ApiKeyAuthFilter.java) 仅在 `aivoice.user.chat-auth-enabled=true` 时被 Spring 注入，匹配路径 `/api/v1/agents/**` 与 `/api/v1/conversations/**`：

| 检查 | 失败码 | 失败 detail |
| --- | --- | --- |
| 无 `X-Device-Id` | `400 DEVICE_ID_REQUIRED` | 请求头 X-Device-Id 必填 |
| 数据库无该 deviceId 或 status≠active | `403 DEVICE_NOT_FOUND` | 设备不存在或未激活 |
| `DeviceOnlineChecker.isDeviceOnline(deviceId)` = false | `503 BRIDGE_NOT_ONLINE` | 设备 Bridge 未连接 |
| 全部通过 | `200`（继续链） | 写 `BridgeRoutingContext.set(userId, deviceId)` |

> **重要简化**：Chat 端**不再要求 `X-Api-Key`**（v1.6 文档里曾写过两个 header，已废弃）。
> API Key 的作用域已收敛为：Bridge 出站 hello 时鉴权 + Admin 接口 provisioning 时签发。
> 客户端日常调用 Chat 接口只需 `X-Device-Id` 一个 header（一次性 provisioning 时由后端把 deviceId 与 API Key 配好）。

[DeviceOnlineChecker](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/DeviceOnlineChecker.java) 是 user 模块声明的接口；relay 模块的 [RelayDeviceOnlineChecker](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/service/RelayDeviceOnlineChecker.java) 是默认实现，查 `BridgeSessionRegistry.hasAuthenticatedBridge(deviceId)`。两个模块之间通过接口解耦，单测可注入 mock。

#### 3.4.7 微信小程序 C 端设备绑定

小程序在用户完成硬件绑定后，携带 `wx.login()` 的 **code** 与硬件 **MAC** 调用公开接口（无需 Admin JWT）：

| 端点 | 方法 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| `/api/v1/devices/bind-and-provision` | POST | 微信 code（`jscode2session`） | MAC → `SN-{12位HEX}`；建/查 `aivoice_user(wechat_openid)`；绑定 `bridge_device`；**首次**签发 apiKey + 安装命令；重复绑定不轮换 key |
| `/api/v1/devices/reset-key` | POST | 微信 code | 校验 device 归属当前 openid 对应 user 后轮换 key，始终返回新 apiKey + 安装命令 |

核心类：

| 类 | 职责 |
| --- | --- |
| [WeChatAuthClient](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/wechat/WeChatAuthClient.java) | 调微信 `sns/jscode2session`，`session_key` 不落库 |
| [DeviceIdNormalizer](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/util/DeviceIdNormalizer.java) | `AA:BB:…` → `SN-AABBCCDDEEFF` |
| [AivoiceUserService](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/AivoiceUserService.java) | 按 `wechat_openid` 查建用户 |
| [DeviceBindService](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/DeviceBindService.java) | bind / reset 编排；跨 user 绑 device → `DEVICE_ALREADY_BOUND` |
| [BridgeInstallCommandBuilder](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/service/BridgeInstallCommandBuilder.java) | 拼装 Linux curl / Windows iwr 安装命令（URL 来自 `aivoice.bridge-public.*`） |
| [DeviceBindController](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/controller/DeviceBindController.java) | REST 入口；Swagger `@Tag(name="Devices")`，无 `@SecurityRequirement` |
| [UserExceptionHandler](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/controller/UserExceptionHandler.java) | `WeChatAuthException` → 401/503；`DeviceBindException` → 403/400 problem+json |

Admin 路径 [`AdminBridgeKeyController`](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/controller/AdminBridgeKeyController.java) **保持不变**（工厂/运维仍可直接传 SN provision）。

> **MAC 抢绑风险（MVP 已知）**：仅凭 MAC 绑定，未做 BLE 硬件在场证明；后续迭代可加强。

#### 3.4.8 LegacyChatRoutingFilter —— chat-auth 关闭时的兜底

[LegacyChatRoutingFilter.java](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/filter/LegacyChatRoutingFilter.java) 仅在 `transport=relay` 且 `chat-auth-enabled=false`（或缺省）时启用：

- 从 `BridgeSessionRegistry.authenticatedSessions()` 取**第一个在线 Bridge**，把 `userId + bridgeId` 写入 `BridgeRoutingContext`
- 也支持 `aivoice.user.legacy-default-bridge-id` 或 `aivoice.relay.default-bridge-id` 指定优先 bridgeId
- 让本地联调 / 内测可以不带 `X-Device-Id` 直接打 chat，链路仍能跑通

### 3.5 持久化层（aivoice-user/entity + mapper）

#### MyBatis-Plus 配置

- 父 POM dependencyManagement 引入 `mybatis-plus-spring-boot3-starter:3.5.9`
- `application.yaml`：`mybatis-plus.configuration.map-underscore-to-camel-case=true` + `type-handlers-package=com.cloudzao.aivoice.user.typehandler`
- `UserAutoConfiguration` 用 `@MapperScan("com.cloudzao.aivoice.user.mapper")` 注册 5 个 BaseMapper

#### UuidTypeHandler

[UuidTypeHandler.java](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/typehandler/UuidTypeHandler.java) 解决 MyBatis 默认不识别 `java.util.UUID` 的痛点：写库时 `setObject(i, uuid, Types.OTHER)`（PG `uuid` 列、H2 PostgreSQL 兼容模式都接受）；读库时把 PG driver 返回的对象统一转 `UUID`。通过 `mybatis-plus.type-handlers-package` 全局注册。

#### 实体表对应（v2.0）

| 实体 | 表 | 关键字段 |
| --- | --- | --- |
| `AivoiceUser` | `aivoice_user` | `id(UUID), display_name, wechat_openid, wechat_unionid, created_at` |
| `BridgeApiKey` | `bridge_api_key` | `id, user_id, device_id(必填), key_hash(64 hex), key_prefix(12 char), status, created_at, revoked_at` |
| `BridgeDevice` | `bridge_device` | `id, user_id, device_id(主路由键), bridge_id(legacy MAC), mac(legacy), status, last_seen_at, created_at` |
| `AivoiceConversation` | `aivoice_conversation` | `id, user_id, device_id, openclaw_session_key, title, model, system_prompt, status, last_message_at, version, created_at, updated_at` |
| `AivoiceChatTurn` | `aivoice_chat_turn` | `id, conversation_id, client_msg_id, model, input/output/cache_*_tokens, total_tokens, estimated_cost_usd, status, error_*, created_at, finished_at`（**无 content**） |

迁移脚本：`deploy/postgres/migrations/20260617_privacy_chat_turn.sql`（`aivoice_message` → `aivoice_chat_turn`，丢弃 content）。

完整 DDL：[deploy/postgres/schema.sql](../deploy/postgres/schema.sql)。**应用启动不做迁移**（`spring.sql.init.mode=never`），新增字段需手工同步 `schema.sql` 与 `aivoice-app/src/test/resources/schema.sql`（H2 测试用）。

### 3.6 配置与启动校验（aivoice-common/config）

#### OpenClawProperties

```java
@ConfigurationProperties(prefix = "openclaw")
public record OpenClawProperties(
        String transport,       // http | relay（默认 relay）
        String baseUrl,
        String token,
        String defaultModel,
        Endpoint endpoint,
        Timeout timeout
) { ... }
```

#### OpenClawClientConfig - fail-fast 校验

[OpenClawClientConfig.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/config/OpenClawClientConfig.java) 在 `@PostConstruct` 阶段强制校验：

- `transport` 必须是 `http` 或 `relay`，其它值直接 fail-fast
- `http` 模式：`baseUrl` + `token` 必填，`endpoint.chat / endpoint.models / timeout.connect / timeout.read` 必填
- `relay` 模式：`baseUrl` / `token` 可空，仅校验 `endpoint` 与 `timeout`
- `openClawRestClient` Bean 仅在 `transport=http`（或缺省）时创建

避免应用以"看起来正常但实际无法对外提供服务"的状态启动。

#### RelayAutoConfiguration

[RelayAutoConfiguration.java](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/config/RelayAutoConfiguration.java) 在 `aivoice.relay.enabled=true`（默认）时启用：

- 校验 `websocket-path` 必填
- 若 `legacy-mode=true`：`bridge-token` + `default-bridge-id` 必填
- 校验 `task-timeout / stream-timeout / heartbeat-interval` 必填
- 注册 `RelayMessageCodec` Bean

#### CorsProperties + CorsConfig

[CorsConfig.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/config/CorsConfig.java) 实现 `WebMvcConfigurer.addCorsMappings(...)`：

- `OPTIONS` 预检请求由 Spring 自动应答，无需在每个 Controller 上手写 `@CrossOrigin`
- 同步 `/api/v1/agents/chat`、流式 `/api/v1/agents/chat/stream`、`/api/v1/auth/login`、`/api/v1/admin/**` 等所有 `/api/**` 端点均统一覆盖
- `/actuator/**`、`/swagger-ui/**`、`/v3/api-docs/**`、`/static/bridge/**` 不在 `path-pattern` 范围内

详细配置项与运行时校验规则见 [§ 4.4 跨域（CORS）配置项](#44-跨域cors配置项)。

#### RestClient Bean 复用策略

`openClawRestClient` Bean 在 `aivoice-common` 中统一构造（仅 `transport=http` 时），预绑定 `baseUrl` + `Authorization: Bearer ${token}` + 连接/读超时。

### 3.7 统一 JSON 响应信封（aivoice-common/web）

所有 `/api/v1/**` REST 业务接口（不含 SSE 正文流、actuator、Swagger）统一返回：

```json
{
  "code": 200,
  "message": "操作成功",
  "data": { }
}
```

| 组件 | 路径 | 职责 |
| --- | --- | --- |
| [ApiResponse.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/web/ApiResponse.java) | common | `{code, message, data}` record + 工厂方法 |
| [ApiResponseBodyAdvice.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/web/ApiResponseBodyAdvice.java) | common | 成功响应自动封装；跳过 `SseEmitter`、已是 `ApiResponse`；DELETE 204 → 200 + `删除成功` |
| [ApiResponseWriter.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/web/ApiResponseWriter.java) | common | Filter / Security 入口写 JSON |

约定：**HTTP 状态码与 body.code 一致**；`message` 为中文提示；业务 DTO 放在 `data` 内层，字段名不变。

### 3.8 异常处理与统一错误响应（aivoice-common/exception + aivoice-user/auth）

#### OpenClawException

[OpenClawException.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/exception/OpenClawException.java) 是上游调用层的"领域异常"，承载 `status`（上游 HTTP 状态码，网络不可达时人为映射为 503）与 `upstreamBody`（上游原始响应体）。

#### GlobalExceptionHandler - ApiResponse

[GlobalExceptionHandler.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/exception/GlobalExceptionHandler.java) 将所有未被 Security 链拦截的异常统一转换为 `application/json` 的 `ApiResponse` 信封 —— **绝不向客户端泄漏 stack trace**。

异常映射策略：

| 异常类型 | 对外 HTTP 状态码 | body.code | 说明 |
| --- | --- | --- | --- |
| `OpenClawException` (401/403) | 502 Bad Gateway | 502 | 上游鉴权问题对调用方表现为"网关错误" |
| `OpenClawException` (404) | 502 Bad Gateway | 502 | 上游路由问题同样视为网关问题 |
| `OpenClawException` (503/504) | 503 Service Unavailable | 503 | 上下游传递性表达"暂时不可用" |
| `OpenClawException` (5xx) | 502 Bad Gateway | 502 | 上游内部错误；`data` 含 `upstreamStatus`/`upstreamBody` |
| `MethodArgumentNotValidException` | 400 Bad Request | 400 | `data` 为 `fieldErrors` 映射 |
| `HttpMessageNotReadableException` | 400 Bad Request | 400 | JSON 解析失败 |
| `IllegalArgumentException` | 400 Bad Request | 400 | 业务参数校验；`message` 来自 [BusinessErrorMessages](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/exception/BusinessErrorMessages.java) |
| `Exception`（兜底） | 500 Internal Server Error | 500 | 仅打印堆栈到日志 |

#### Security 链错误响应

`/api/v1/admin/**` 链的 401/403 由：

- [ProblemAuthenticationEntryPoint](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/auth/ProblemAuthenticationEntryPoint.java) → 401：`{code:401, message:"未认证或登录已失效，请重新登录", data:null}`
- [ProblemAccessDeniedHandler](../aivoice-user/src/main/java/com/cloudzao/aivoice/user/auth/ProblemAccessDeniedHandler.java) → 403：`{code:403, message:"无访问权限", data:null}`

`ApiKeyAuthFilter` 在 chat 链上直接写 `ApiResponse` JSON（不走 Security entrypoint），保持 `/api/v1/agents/**` 的错误响应风格一致。

### 3.9 健康探活（aivoice-agent/health + aivoice-relay/health）

#### OpenClawHealthIndicator（子项 openclaw）

[OpenClawHealthIndicator.java](../aivoice-agent/src/main/java/com/cloudzao/aivoice/agent/health/OpenClawHealthIndicator.java) 根据 `openclaw.transport` 切换探活方式：

- `transport=http`：直接 `client.listModelsRaw()` 调 Gateway；UP 时返回 `transport=http, baseUrl, endpoint, latencyMs, responseSize`
- `transport=relay`：
  - 先检查 `BridgeSessionRegistry.authenticatedSessions()` 是否非空，否则 DOWN（`bridgeConnected=false, error=BRIDGE_OFFLINE`）
  - 取第一个 session → 设置 `BridgeRoutingContext(userId, bridgeId)` → 通过 Relay 跑 `task.models` 探活
  - UP 时返回 `transport=relay, bridgeConnected, onlineBridgeCount, latencyMs, responseSize`

#### RelayHealthIndicator（子项 relay）

[RelayHealthIndicator.java](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/health/RelayHealthIndicator.java) 仅检查 session 注册表，**不**真的跑探活任务，开销最小：

- 在线 Bridge 数为 0 → DOWN（`bridgeConnected=false, onlineBridgeCount=0, error=BRIDGE_OFFLINE`）
- 有在线 Bridge → UP（`bridgeConnected=true, onlineBridgeCount, bridgeId, sessionId, lastPongAt`）

#### RelayHeartbeatService

[RelayHeartbeatService.java](../aivoice-relay/src/main/java/com/cloudzao/aivoice/relay/service/RelayHeartbeatService.java) 在 `@PostConstruct` 启动单线程 `ScheduledExecutorService`，按 `aivoice.relay.heartbeat-interval` 周期向所有在线 Bridge 发 `ping`：

- 若 `now - lastPongAt > 2 * heartbeatInterval` → 关闭会话（CloseStatus.GOING_AWAY + `HEARTBEAT_STALE`），从注册表注销
- ping 发送失败也立即关闭并注销
- `@PreDestroy` 时停止 scheduler

> Bridge 端 [BridgeConnectionManager](../aivoice-bridge/src/main/java/com/cloudzao/aivoice/bridge/client/BridgeConnectionManager.java) 也按服务端 hello.ok 返回的 `heartbeatIntervalSec` 主动发 ping；
> 两端各自检测对侧失联，确保网络中间设备（NAT / 反代）不会因 idle 静默断连。

#### Actuator 端点接入

`application.yaml` 已开启 `probes.enabled=true`，K8s 可直接接入 `/actuator/health/liveness` 与 `/actuator/health/readiness`。

### 3.9 Bridge 静态资源（aivoice-app/config）

[BridgeStaticResourceConfig.java](../aivoice-app/src/main/java/com/cloudzao/aivoice/config/BridgeStaticResourceConfig.java) 将服务器本地目录映射为 `/static/bridge/**`，让用户可以直接 `curl -fsSL http://<host>/static/bridge/install.sh | bash -s ...` 一键安装 Bridge，**无需** Nginx 单独配置 location：

- `aivoice.bridge-static.directory`（默认 `/www/wwwroot/aivoice/static/bridge`）→ `/static/bridge/**`
- 启动时 `@PostConstruct` 打日志：目录不存在则 WARN，存在则 INFO 输出绝对路径
- 缓存 5 分钟（`setCachePeriod(300)`）
- 路径不在 CORS `path-pattern: /api/**` 范围，是同源/直接 GET 访问

---

## 4. 配置说明

[application.yaml](../aivoice-app/src/main/resources/application.yaml) 完整配置（敏感值由 `application-local.yaml` 或环境变量注入）：

```yaml
spring:
  application:
    name: AIVoice
  profiles:
    active: ${SPRING_PROFILES_ACTIVE:local}
  datasource:
    url: jdbc:postgresql://${PG_HOST:localhost}:${PG_PORT:5432}/${PG_DB:aivoice}
    username: ${PG_USER:aivoice}
    password: ${PG_PASSWORD}                     # 敏感：仅由 application-local.yaml / 环境变量注入
  sql:
    init:
      mode: never                                # 应用不做迁移；schema 由人工执行 deploy/postgres/schema.sql

mybatis-plus:
  configuration:
    map-underscore-to-camel-case: true
  type-handlers-package: com.cloudzao.aivoice.user.typehandler

server:
  port: ${SERVER_PORT:8080}
  forward-headers-strategy: framework            # Nginx / 宝塔反代时识别 X-Forwarded-*
  error:
    include-stacktrace: never

openclaw:
  transport: ${OPENCLAW_TRANSPORT:relay}         # 默认 relay；本地直连调试设 http
  base-url: ${OPENCLAW_GATEWAY_URL:http://127.0.0.1:18789}
  token: ${OPENCLAW_GATEWAY_TOKEN:}              # 敏感：仅 transport=http 时必填
  default-model: ${OPENCLAW_DEFAULT_MODEL:openclaw}
  endpoint:
    chat: /v1/chat/completions
    models: /v1/models
  timeout:
    connect: 5s
    read: 120s

aivoice:
  cors:
    enabled: ${AIVOICE_CORS_ENABLED:true}
    path-pattern: /api/**
    allowed-origin-patterns:
      - http://localhost:[*]
      - http://127.0.0.1:[*]
      - https://localhost:[*]
      - https://127.0.0.1:[*]
      - capacitor://localhost
      - ionic://localhost
      - http://localhost
    allowed-methods: [GET, POST, PUT, DELETE, OPTIONS, HEAD]
    allowed-headers: ["*"]
    exposed-headers: [Content-Disposition]
    allow-credentials: false
    max-age: 1h
  relay:
    enabled: ${AIVOICE_RELAY_ENABLED:true}
    websocket-path: /api/v1/relay/bridge
    bridge-token: ${AIVOICE_BRIDGE_TOKEN:dev-bridge-token}   # 内测默认；上线置真值并关 legacy
    default-bridge-id: ${AIVOICE_BRIDGE_ID:home-pc}
    legacy-mode: ${AIVOICE_RELAY_LEGACY_MODE:true}
    task-timeout: 120s
    stream-timeout: 300s
    heartbeat-interval: 30s
  bridge-static:                                 # Bridge 安装包静态目录
    enabled: ${AIVOICE_BRIDGE_STATIC_ENABLED:true}
    directory: ${AIVOICE_BRIDGE_STATIC_DIR:/www/wwwroot/aivoice/static/bridge}
    path-pattern: /static/bridge/**
  user:
    chat-auth-enabled: ${AIVOICE_CHAT_AUTH_ENABLED:true}     # true=chat 必须带 X-Device-Id；false=走 Legacy 兜底
    legacy-default-bridge-id: ${AIVOICE_BRIDGE_ID:home-pc}
    relay-legacy-mode: ${AIVOICE_RELAY_LEGACY_MODE:false}    # true=允许 dev-bridge-token 全局兜底
    legacy-bridge-token: ${AIVOICE_BRIDGE_TOKEN:dev-bridge-token}
  auth:
    jwt:
      secret: ${AIVOICE_JWT_SECRET}              # 敏感：必须 ≥ 32 bytes（UTF-8）
      issuer: aivoice
      expiration: 24h
    admin:
      username: ${AIVOICE_ADMIN_USERNAME:admin}
      password: ${AIVOICE_ADMIN_PASSWORD}        # 敏感

management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics
  endpoint:
    health:
      show-details: when-authorized
      probes:
        enabled: true

springdoc:
  default-server-url: ${SPRINGDOC_DEFAULT_SERVER_URL:}       # 留空 = 同源；反代/本机可显式指定
  api-docs:
    path: /v3/api-docs
    enabled: true
  swagger-ui:
    path: /swagger-ui.html
    operations-sorter: alpha
    tags-sorter: alpha
    display-request-duration: true
    try-it-out-enabled: true
  packages-to-scan: com.cloudzao.aivoice
  paths-to-match: /api/**
  default-produces-media-type: application/json
  show-actuator: false

logging:
  level:
    com.cloudzao.aivoice: INFO
```

### 4.1 PostgreSQL 数据源

| Key | 必填 | 默认 | 推荐来源 | 说明 |
| --- | :---: | --- | --- | --- |
| `PG_HOST` | 否 | `localhost` | env | PostgreSQL 主机 |
| `PG_PORT` | 否 | `5432` | env | 端口 |
| `PG_DB` | 否 | `aivoice` | env | 数据库名 |
| `PG_USER` | 否 | `aivoice` | env | 业务账号 |
| `PG_PASSWORD` | **是** | —— | env / `application-local.yaml` | 业务账号密码；**仓库不留真值** |

应用启动**不做** schema 迁移（`spring.sql.init.mode=never`）。首次部署：

```bash
# 1. 用 postgres 超级用户登录目标库
psql -h <host> -U postgres -d aivoice -f deploy/postgres/schema.sql
# 2. 脚本是幂等的（IF NOT EXISTS / IF EXISTS），重跑无害；新增字段在该文件追加并手工同步
```

测试用 H2 在 `aivoice-app/src/test/resources/schema.sql` 维护独立的 PostgreSQL 兼容 schema，**两处 DDL 必须同步变更**。

### 4.2 OpenClaw 配置项

| Key | 必填 | 默认 | 推荐来源 | 说明 |
| --- | :---: | --- | --- | --- |
| `openclaw.transport` | 否 | `relay` | `OPENCLAW_TRANSPORT` | `http` 直连 Gateway；`relay` 经 Bridge 转发 |
| `openclaw.base-url` | `http` 时必填 | `http://127.0.0.1:18789` | `OPENCLAW_GATEWAY_URL` | OpenClaw Gateway 根地址 |
| `openclaw.token` | `http` 时必填 | 空 | `OPENCLAW_GATEWAY_TOKEN` | Gateway 共享密钥；`relay` 模式不使用 |
| `openclaw.default-model` | 否 | `openclaw` | `OPENCLAW_DEFAULT_MODEL` | 调用方未传 `model` 时使用 |
| `openclaw.endpoint.chat` | 是 | `/v1/chat/completions` | yaml | OpenAI 兼容路径 |
| `openclaw.endpoint.models` | 是 | `/v1/models` | yaml | 探活路径 |
| `openclaw.timeout.connect` | 是 | `5s` | yaml | TCP 建联超时 |
| `openclaw.timeout.read` | 是 | `120s` | yaml | LLM 推理慢，建议 ≥ 30s |

### 4.3 Relay 配置项（`openclaw.transport=relay` 时）

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.relay.enabled` | `true` | `AIVOICE_RELAY_ENABLED` | Relay WebSocket Hub 总开关 |
| `aivoice.relay.websocket-path` | `/api/v1/relay/bridge` | yaml | Bridge 出站连接路径 |
| `aivoice.relay.bridge-token` | `dev-bridge-token` | `AIVOICE_BRIDGE_TOKEN` | legacy 模式下的全局 Bridge token；上线必须改 |
| `aivoice.relay.default-bridge-id` | `home-pc` | `AIVOICE_BRIDGE_ID` | legacy 模式下的默认 Bridge 标识 |
| `aivoice.relay.legacy-mode` | `true` | `AIVOICE_RELAY_LEGACY_MODE` | 校验配置时是否要求 bridge-token + default-bridge-id 非空（旧 Bridge 兼容） |
| `aivoice.relay.task-timeout` | `120s` | yaml | 同步任务等待 Bridge 响应超时 |
| `aivoice.relay.stream-timeout` | `300s` | yaml | 流式任务总超时 |
| `aivoice.relay.heartbeat-interval` | `30s` | yaml | 服务端主动 ping 间隔；Bridge 端也按本值发 ping |

### 4.4 用户与鉴权配置项

#### `aivoice.user.*`

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.user.chat-auth-enabled` | `true` | `AIVOICE_CHAT_AUTH_ENABLED` | `true` 时 chat 必须带 `X-Device-Id` 并命中 `bridge_device`；`false` 走 `LegacyChatRoutingFilter` 自动挑在线 Bridge |
| `aivoice.user.legacy-default-bridge-id` | `home-pc` | `AIVOICE_BRIDGE_ID` | chat-auth 关闭时的默认 bridgeId |
| `aivoice.user.relay-legacy-mode` | `false` | `AIVOICE_RELAY_LEGACY_MODE` | `true` 时允许 Bridge 用 `legacy-bridge-token` 全局 hello（绕过 API Key 表）；上线必须 `false` |
| `aivoice.user.legacy-bridge-token` | `dev-bridge-token` | `AIVOICE_BRIDGE_TOKEN` | legacy 模式的全局 Bridge token |

#### `aivoice.chat.*`（标题生成）

| 配置项 | 默认值 | 环境变量 | 说明 |
| --- | --- | --- | --- |
| `aivoice.chat.title.enabled` | `false` | — | 是否异步生成会话标题（一期默认关） |
| `aivoice.chat.title.model` | `openclaw` | — | 标题生成用的模型 |

> v2.0 已移除 `aivoice.chat.history.*`（云不再拼历史上下文）。

#### `aivoice.usage.pricing.*`（v2.0 费用估算）

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `aivoice.usage.pricing.default-pricing.input-per-million` | `0.15` | 输入 Token 单价（USD/1M） |
| `aivoice.usage.pricing.default-pricing.output-per-million` | `0.60` | 输出 Token 单价 |
| `aivoice.usage.pricing.default-pricing.cache-read-per-million` | `0.075` | 缓存读取单价 |
| `aivoice.usage.pricing.default-pricing.cache-write-per-million` | `0.30` | 缓存写入单价 |
| `aivoice.usage.pricing.models.<model>.*` | — | 按模型覆盖默认价目表 |

`UsageCostCalculator` 在 `ChatService.finishTurn` 时写入 `estimated_cost_usd`；未配置 model 时 cost 为 null。

> **上线开关组合**：`chat-auth-enabled=true` + `relay-legacy-mode=false`（强制 per-user API Key + 设备表校验）。
> 本地联调可全开 legacy：`chat-auth-enabled=false` + `relay-legacy-mode=true`，chat 不带 header、Bridge 用 `dev-bridge-token` 都能跑通。

#### `aivoice.auth.jwt.*`

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.auth.jwt.secret` | —— | `AIVOICE_JWT_SECRET` | HS256 密钥，**必须 ≥ 32 bytes（UTF-8）**，否则 `JwtTokenService` 启动 fail-fast；生成：`openssl rand -hex 32` |
| `aivoice.auth.jwt.issuer` | `aivoice` | yaml | JWT `iss` claim，parser `requireIssuer` 校验 |
| `aivoice.auth.jwt.expiration` | `24h` | yaml | Access Token TTL |

#### `aivoice.auth.admin.*`

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.auth.admin.username` | `admin` | `AIVOICE_ADMIN_USERNAME` | Admin 登录用户名 |
| `aivoice.auth.admin.password` | —— | `AIVOICE_ADMIN_PASSWORD` | 明文密码（MVP 简化；后续替换为 bcrypt+DB） |

> **安全红线**：JWT secret 与 admin password 严禁出现在仓库或日志；首次部署务必改默认值。

#### `aivoice.wechat.*`（小程序 C 端）

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.wechat.app-id` | —— | `WECHAT_APP_ID` | 微信小程序 AppID；`bind-and-provision` / `reset-key` 必填 |
| `aivoice.wechat.app-secret` | —— | `WECHAT_APP_SECRET` | 微信小程序 AppSecret |

#### `aivoice.bridge-public.*`（C 端安装命令）

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.bridge-public.base-url` | `http://47.83.8.169:18080` | `AIVOICE_BRIDGE_PUBLIC_BASE_URL` | 拼 curl/iwr 安装脚本用的公网 HTTP 根地址（不含尾斜杠） |
| `aivoice.bridge-public.relay-url` | `ws://47.83.8.169:18080/api/v1/relay/bridge` | `AIVOICE_BRIDGE_PUBLIC_RELAY_URL` | Relay WebSocket 地址（文档/后续脚本用；`install.sh` 内仍硬编码，另开任务） |

### 4.5 Bridge 安装包静态目录

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.bridge-static.enabled` | `true` | `AIVOICE_BRIDGE_STATIC_ENABLED` | 总开关；`false` 时不注册 `/static/bridge/**` |
| `aivoice.bridge-static.directory` | `/www/wwwroot/aivoice/static/bridge` | `AIVOICE_BRIDGE_STATIC_DIR` | 服务器本地目录；运维上传 `deploy/artifacts/bridge/` 内容到该路径 |
| `aivoice.bridge-static.path-pattern` | `/static/bridge/**` | yaml | URL 路径 |

> 用户安装 Bridge 只需：`curl -fsSL https://<host>/static/bridge/install.sh | bash -s -- --api-key ock_xxx --device-id SN-001`

### 4.6 多环境策略

通过 `SPRING_PROFILES_ACTIVE` 切换环境：

- `local`（默认）：本机开发；敏感值放 `aivoice-app/src/main/resources/application-local.yaml`（已被 `.gitignore` 排除不入库；`maven-jar-plugin` 排除不打进可部署 jar，但**会**进入 `target/classes` 供 IDE / `spring-boot:run` 加载）
- `prod`：云端部署；所有敏感值通过 `deploy/server/env.sh` 注入到环境变量，参见 [§ 5.4](#54-云端服务器部署)

`application-local.yaml.example` 是模板：

```yaml
# 复制为 application-local.yaml 后填真值
spring:
  datasource:
    password: CHANGE_ME
openclaw:
  token: ""                                       # transport=relay 可留空
aivoice:
  auth:
    jwt:
      secret: CHANGE_ME_min_32_bytes_xxxxxxxxxxxxxxxxxxxxxxxxx
    admin:
      username: admin
      password: CHANGE_ME
```

### 4.7 OpenAPI / Swagger 配置项

[application.yaml](../aivoice-app/src/main/resources/application.yaml) 中 `springdoc.*` 一段控制接口文档行为：

| Key | 默认 | 说明 |
| --- | --- | --- |
| `springdoc.default-server-url` | 空（同源） | Swagger Try-it-out 时的 base URL；反代场景可填 `https://api.aivoice.cloudzao.com`，本地可填 `http://127.0.0.1:8080` |
| `springdoc.api-docs.path` | `/v3/api-docs` | OpenAPI JSON 路径；追加 `.yaml` 可拿到 YAML 版本 |
| `springdoc.api-docs.enabled` | `true` | 生产环境如需关闭文档暴露，设为 `false` |
| `springdoc.swagger-ui.path` | `/swagger-ui.html` | Swagger UI 入口 |
| `springdoc.swagger-ui.operations-sorter` | `alpha` | UI 中接口按字母排序 |
| `springdoc.swagger-ui.tags-sorter` | `alpha` | Tag 按字母排序 |
| `springdoc.swagger-ui.display-request-duration` | `true` | "Try it out" 时显示请求耗时 |
| `springdoc.swagger-ui.try-it-out-enabled` | `true` | 直接在 UI 中发起真实调用 |
| `springdoc.packages-to-scan` | `com.cloudzao.aivoice` | 限定扫描范围 |
| `springdoc.paths-to-match` | `/api/**` | 仅暴露业务 API |
| `springdoc.show-actuator` | `false` | Actuator 端点不进 OpenAPI 文档 |

> **生产建议**：在 `application-prod.yaml` 中设 `springdoc.api-docs.enabled: false` 与 `springdoc.swagger-ui.enabled: false`，
> 或通过 Spring Security 把 `/v3/api-docs/**` 与 `/swagger-ui/**` 限制到内部 IP。

### 4.8 跨域（CORS）配置项

| Key | 默认 | 推荐来源 | 说明 |
| --- | --- | --- | --- |
| `aivoice.cors.enabled` | `true` | `AIVOICE_CORS_ENABLED` | 总开关；`false` 时本配置类不加载（`@ConditionalOnProperty`） |
| `aivoice.cors.path-pattern` | `/api/**` | yaml | CORS 生效路径；`/actuator/**`、`/swagger-ui/**`、`/v3/api-docs/**`、`/static/bridge/**` **不在范围内** |
| `aivoice.cors.allowed-origin-patterns` | localhost / capacitor 等 | `AIVOICE_CORS_ALLOWED_ORIGINS` | **不要写成 `allowed-origins`**；patterns 形式（`http://localhost:[*]`）支持通配 |
| `aivoice.cors.allowed-methods` | `GET,POST,PUT,DELETE,OPTIONS,HEAD` | yaml | 允许的 HTTP 方法 |
| `aivoice.cors.allowed-headers` | `["*"]` | yaml | 请求 header 白名单；已隐含放行 `Authorization` / `X-Device-Id` |
| `aivoice.cors.exposed-headers` | `[Content-Disposition]` | yaml | 浏览器默认仅暴露 6 个 simple header；按需追加 |
| `aivoice.cors.allow-credentials` | `false` | yaml | 当前阶段用 header 鉴权，不依赖 cookie |
| `aivoice.cors.max-age` | `1h` | yaml | 浏览器对 OPTIONS 预检结果的缓存时长 |

启动期 fail-fast 校验（[CorsConfig.validate()](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/config/CorsConfig.java)）：`path-pattern` 不能为空、`allowed-origin-patterns` 不能为空、`allow-credentials=true` 与 `allowed-origin-patterns` 含 `*` 不能共存。

#### 端到端验证

```bash
# 1. 允许的 origin → 200，回显具体来源
curl -i -X OPTIONS http://127.0.0.1:8080/api/v1/agents/chat \
  -H "Origin: http://localhost:5173" \
  -H "Access-Control-Request-Method: POST" \
  -H "Access-Control-Request-Headers: Content-Type,X-Device-Id"

# 2. 不在白名单 → 403，不带 Access-Control-Allow-Origin
curl -i -X OPTIONS http://127.0.0.1:8080/api/v1/agents/chat \
  -H "Origin: https://evil.example.com" \
  -H "Access-Control-Request-Method: POST"
```

集成测试覆盖 4 个核心场景：[CorsIntegrationTest.java](../aivoice-app/src/test/java/com/cloudzao/aivoice/cors/CorsIntegrationTest.java)。

### 4.9 Bridge 端配置项（`aivoice-bridge` 独立 jar 用）

[BridgeProperties.java](../aivoice-bridge/src/main/java/com/cloudzao/aivoice/bridge/config/BridgeProperties.java) 由 [BridgeAutoConfiguration](../aivoice-bridge/src/main/java/com/cloudzao/aivoice/bridge/config/BridgeAutoConfiguration.java) 按以下优先级解析：

1. **环境变量**（最高优先级）
2. **本地配置文件** `%LOCALAPPDATA%\AIVoice\bridge\config.json`（Windows）或 `~/.aivoice/bridge/config.json`（Linux/macOS）
3. **默认值**（最低优先级，仅 `relayUrl` / `localGatewayUrl` 等无敏感字段有默认值）

| Bridge 字段 | 环境变量 | config.json 字段 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `relayUrl` | `AIVOICE_RELAY_URL` | `relayUrl` | `ws://127.0.0.1:18080/api/v1/relay/bridge` | Bridge 出站连接的 Relay URL |
| `bridgeToken` | `AIVOICE_BRIDGE_TOKEN` | `apiKey` | 空（fail-fast） | API Key（生产）或 dev-bridge-token（legacy） |
| `deviceId` | `AIVOICE_DEVICE_ID` | `deviceId` / `bridgeId` | 空（fail-fast） | 外部 deviceId（出厂 SN）；与后端 `bridge_device.device_id` 完全一致 |
| `localGatewayUrl` | `OPENCLAW_GATEWAY_URL` | `localGatewayUrl` | `http://127.0.0.1:18789` | 本机 OpenClaw Gateway |
| `localGatewayToken` | `OPENCLAW_GATEWAY_TOKEN` | `localGatewayToken` | 空（fail-fast） | OpenClaw Gateway token（`openclaw doctor` 可查） |
| `platform` | `AIVOICE_BRIDGE_PLATFORM` | —— | `windows` | hello 上报的平台标识 |
| 其它 | —— | —— | 见 BridgeAutoConfiguration | `chatPath=/v1/chat/completions`、`modelsPath=/v1/models`、超时 5s/120s、重连退避 1s→30s |

> `BridgeIdResolver` 已不再用于服务端鉴权，仅作为 `AIVOICE_DEVICE_MAC` 显式覆盖时的 MAC → `hw-{mac}` 工具方法保留；
> Bridge 启动时 `deviceId` **必须由配置（env / config.json）显式提供**，否则 fail-fast。

---

## 5. 启动与运行

### 5.1 前置条件

1. **JDK 21**（建议 Temurin 21.0.x）
2. **PostgreSQL 16**（本地 `deploy/postgres/docker-compose.yml` 一键起；生产用云数据库或独立部署）
3. **OpenClaw Gateway** 运行在用户本机 `127.0.0.1:18789`；`openclaw doctor --generate-gateway-token` 拿一次性 token
4. **复制本地配置模板**：

```powershell
cp aivoice-app/src/main/resources/application-local.yaml.example aivoice-app/src/main/resources/application-local.yaml
# 编辑 application-local.yaml：填 PG 密码 / JWT secret / admin password
```

5. **首次创建数据库**（仅一次）：

```bash
# 用 postgres 超级用户连本机 PG
psql -h 127.0.0.1 -U postgres -c "CREATE USER aivoice WITH PASSWORD '<strong-pwd>';"
psql -h 127.0.0.1 -U postgres -c "CREATE DATABASE aivoice OWNER aivoice;"
psql -h 127.0.0.1 -U postgres -d aivoice -f deploy/postgres/schema.sql
```

### 5.2 启动命令清单

```powershell
# 1. 设置敏感环境变量（PowerShell；linux/mac 改 export）
$env:PG_PASSWORD          = "<your-pg-pwd>"
$env:OPENCLAW_GATEWAY_TOKEN = "<your-gateway-token>"   # transport=http 调试时；transport=relay 可留空
$env:AIVOICE_JWT_SECRET   = "<≥32 bytes>"
$env:AIVOICE_ADMIN_PASSWORD = "<strong-pwd>"

# 2. 编译并运行单元测试（不启动 Spring 上下文）
.\mvnw.cmd -pl aivoice-agent -am test

# 3.【铁律】凡是修改过任意子模块 pom.xml，先 install 再启动
.\mvnw.cmd -DskipTests install

# 4. 启动应用
cd aivoice-app
..\mvnw.cmd spring-boot:run
cd ..

# 5. 打可运行 jar（产物在 aivoice-app/target/）
.\mvnw.cmd -pl aivoice-app -am package
java -jar .\aivoice-app\target\aivoice-app-0.0.1-SNAPSHOT.jar
```

> **避坑速查**：启动后 `/v3/api-docs`、`/swagger-ui.html` 等返回 500（`NoResourceFoundException`），
> 但启动日志干净 + `Started AiVoiceApplication` 出现 —— 99% 是上面第 3 步 `mvn install` 没跑。

启动成功后日志关键标识：

```
OpenClaw relay transport configured: defaultModel=openclaw
Relay configured: path=/api/v1/relay/bridge, legacyMode=true, defaultBridgeId=home-pc, ...
Relay heartbeat started: interval=PT30S
Bridge 静态资源: /static/bridge/** -> /www/wwwroot/aivoice/static/bridge
Tomcat started on port 8080 (http)
Started AiVoiceApplication in 3.x seconds
```

### 5.3 冒烟测试

```powershell
# 1. 健康探活（包含 PG / OpenClaw / Relay 子项）
curl http://127.0.0.1:8080/actuator/health

# 2. OpenAPI 文档
Start-Process http://127.0.0.1:8080/swagger-ui.html

# 3. 管理员登录拿 JWT
$resp = curl -s -X POST http://127.0.0.1:8080/api/v1/auth/login `
  -H "Content-Type: application/json" `
  -d '{\"username\":\"admin\",\"password\":\"<your-admin-pwd>\"}' | ConvertFrom-Json
$jwt = $resp.accessToken

# 4. provisioning 一个设备
curl -X POST http://127.0.0.1:8080/api/v1/admin/devices/provision `
  -H "Authorization: Bearer $jwt" `
  -H "Content-Type: application/json" `
  -d '{\"deviceId\":\"SN-DEMO-001\"}'
# 返回 {userId, deviceId:"SN-DEMO-001", apiKey:"ock_xxx", keyPrefix, createdAt}
# apiKey 仅此一次返回，存好它

# 5. 启动 Bridge（见 §5.5）后，调用 chat
curl -X POST http://127.0.0.1:8080/api/v1/agents/chat `
  -H "Content-Type: application/json" `
  -H "X-Device-Id: SN-DEMO-001" `
  -d '{\"message\":\"你好，介绍一下自己\"}'
```

### 5.4 云端服务器部署

复制 `deploy/server/env.example` 为 `env.sh`，填入真值后 `source env.sh && ./start.sh`：

```bash
# 关键变量
export SERVER_PORT=18080
export OPENCLAW_TRANSPORT=relay
export AIVOICE_RELAY_ENABLED=true

# PostgreSQL
export PG_HOST=127.0.0.1
export PG_USER=aivoice
export PG_PASSWORD=<strong-pwd>

# 鉴权（强密码必填）
export AIVOICE_ADMIN_USERNAME=admin
export AIVOICE_ADMIN_PASSWORD=<strong-pwd>
export AIVOICE_JWT_SECRET=$(openssl rand -base64 48)

# 内测过渡（上线 per-user API Key 时改）
export AIVOICE_BRIDGE_TOKEN=dev-bridge-token
export AIVOICE_RELAY_LEGACY_MODE=true
export AIVOICE_CHAT_AUTH_ENABLED=false

# 上线后启用 per-user API Key：
# export AIVOICE_CHAT_AUTH_ENABLED=true
# export AIVOICE_RELAY_LEGACY_MODE=false

# Bridge 安装包静态目录（宝塔 Java 项目无需 Nginx 单独 location）
export AIVOICE_BRIDGE_STATIC_ENABLED=true
export AIVOICE_BRIDGE_STATIC_DIR=/www/wwwroot/aivoice/static/bridge

export SPRING_PROFILES_ACTIVE=prod
```

Nginx 反代关键点（参考 `deploy/server/nginx-static-bridge.conf.example`）：

- `/api/v1/relay/bridge` 必须传 `Upgrade` / `Connection: upgrade`、`proxy_read_timeout 3600s`、关闭 buffering（WebSocket）
- `/api/v1/agents/chat/stream` 关闭 `proxy_buffering` 与 `proxy_cache`，`Content-Type: text/event-stream` 才能逐字到达浏览器
- `/static/bridge/**` 反代回 Spring Boot 即可（无需配置 location 直读磁盘）

### 5.5 用户本机 Bridge 一键安装

```bash
# Linux/macOS
curl -fsSL http://<host>:18080/static/bridge/install.sh \
  | bash -s -- --api-key ock_xxx --device-id SN-DEMO-001

# Windows（PowerShell 管理员）
iwr -useb http://<host>:18080/static/bridge/install.ps1 \
  | iex; install.ps1 -ApiKey ock_xxx -DeviceId SN-DEMO-001
```

脚本会：

1. 检查/安装 JDK 21 到 `~/.aivoice/jdk21`（清华镜像 Adoptium）
2. 下载 `aivoice-bridge.jar`（默认从 OSS）到 `~/.aivoice/bridge/`
3. 写入 `config.json`（含 apiKey / deviceId / relayUrl / localGatewayUrl）
4. 注册 systemd 服务 `aivoice-bridge`，自动启动

成功标志：bridge 日志出现 `Bridge hello ok: relaySessionId=..., heartbeatIntervalSec=30`。
失败时 hello.reject 的 `reason` 字段即问题原因（`INVALID_TOKEN` / `INVALID_DEVICE_ID` / `DEVICE_BOUND_TO_OTHER_USER`）。

---

## 6. 接口契约

> **优先以 Swagger UI 为准**：本章给出的请求/响应示例仅作为速览，**真正的契约以 OpenAPI 文档为准**，
> 通过 [springdoc-openapi](https://springdoc.org/) 直接由控制器与 DTO 上的 `@Operation` / `@Schema` 注解生成。

### 6.1 在线 OpenAPI 文档（Swagger UI）

| 端点 | 用途 |
| --- | --- |
| `/swagger-ui.html` | 交互式 UI |
| `/v3/api-docs` | OpenAPI 3 JSON |
| `/v3/api-docs.yaml` | OpenAPI 3 YAML |

#### 文档元数据

[OpenApiConfig.java](../aivoice-common/src/main/java/com/cloudzao/aivoice/common/config/OpenApiConfig.java) 集中声明 title / version / contact / license，并预注册 `bearerAuth` 安全方案。

[SecurityConfig](../aivoice-app/src/main/java/com/cloudzao/aivoice/config/SecurityConfig.java) 类级 `@SecurityScheme(name="bearerAuth", type=HTTP, scheme="bearer", bearerFormat="JWT")` 同时注册到 OpenAPI 文档；`AdminBridgeKeyController` 用 `@SecurityRequirement(name="bearerAuth")` 标注需要 JWT 的接口，Swagger UI "Authorize" 按钮粘贴 JWT 即可直接 try-it-out。

### 6.2 `POST /api/v1/auth/login`（管理员登录）

#### 请求

```json
{ "username": "admin", "password": "<password>" }
```

#### 响应（HTTP 200）

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {
    "tokenType": "Bearer",
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "expiresIn": 86400
  }
}
```

#### 错误

- `400`：`{code:400, message:"请求参数校验失败", data:{fieldErrors:{...}}}`
- `401`：`{code:401, message:"用户名或密码错误", data:null}`

### 6.3 Admin 设备 Key 管理（v1.8 起按 device 维度）

> v1.8 废弃 `POST /api/v1/admin/bridge-keys` 与 `POST /api/v1/admin/bridge-keys/{userId}/reset`（按 user 维度签发 key）。
> 所有管理端 Key 操作统一按 **deviceId** 进行；`bridge_api_key.device_id` 为 NOT NULL，同一 device 同时只允许一把 `active` key。

#### `POST /api/v1/admin/devices/provision`

需 JWT。不存在则自动建 user/device；存在则复用。每次调用**仅撤销该 device 的 active key** 后签发新 key。

请求/响应同 §6.5（历史章节保留示例）。

#### `POST /api/v1/admin/devices/{deviceId}/reset`

需 JWT。device 必须已存在；撤销该 device 的 active key 后签发新 key。响应体同 `ProvisionDeviceResponse`。

#### `POST /api/v1/admin/devices/{deviceId}/revoke`

需 JWT。仅撤销该 device 的 active key，不发新 key。

```json
{ "deviceId": "SN-DEMO-001", "revokedKeys": 1 }
```

### 6.3.1 小程序 C 端设备绑定（公开接口）

> 鉴权靠微信 `code`，走 `defaultChain` `permitAll`；**不需要** Bearer JWT 或 `X-Api-Key`。

#### `POST /api/v1/devices/bind-and-provision`

**请求**：

```json
{
  "code": "081xxxx",
  "mac": "AA:BB:CC:DD:EE:FF"
}
```

**成功 200**（字段在 `data` 内）：

| 字段 | 说明 |
| --- | --- |
| `data.userId` | `aivoice_user.id` |
| `data.deviceId` | 规范化后 `SN-AABBCCDDEEFF` |
| `data.mac` | 展示格式 `AA:BB:CC:DD:EE:FF` |
| `data.apiKey` | 仅**首次签发**或 reset 后返回明文；重复绑定为 `null`（字段省略） |
| `data.keyPrefix` | 有 active key 时返回 |
| `data.hasActiveKey` | 是否已有 active key |
| `data.installCommandLinux` | 有 `apiKey` 时填充 |
| `data.installCommandWindows` | 有 `apiKey` 时填充 |

**错误**（`ApiResponse`，HTTP 状态与 `code` 一致）：

| HTTP | code | 场景 |
| --- | --- | --- |
| `400` | `INVALID_MAC` | MAC 非法 |
| `401` | `WECHAT_AUTH_FAILED` | code 无效/过期 |
| `403` | `DEVICE_ALREADY_BOUND` | device 已属其他 openid/user |
| `503` | `WECHAT_UNAVAILABLE` | 调微信超时/网络失败 |

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/devices/bind-and-provision \
  -H 'Content-Type: application/json' \
  -d '{"code":"081xxxx","mac":"AA:BB:CC:DD:EE:FF"}'
```

#### `POST /api/v1/devices/reset-key`

请求体同 bind-and-provision（`code` + `mac`）。校验 device 归属当前 user 后轮换 key，**始终**返回新 `apiKey` + 安装命令。

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/devices/reset-key \
  -H 'Content-Type: application/json' \
  -d '{"code":"081xxxx","mac":"AA:BB:CC:DD:EE:FF"}'
```

### 6.4 `POST /api/v1/conversations`（创建会话）

需 `X-Device-Id`（与 chat 相同鉴权链）。请求体可选 `title` / `model` / `systemPrompt`。

### 6.5 `GET /api/v1/conversations`（会话列表）

查询参数：`page`（默认 1）、`size`（默认 20）。**按当前 `X-Device-Id` 过滤**，仅返回该设备下的会话。响应为 `{ records, page, size, total }`；`ConversationResponse` 含 `openclawSessionKey`（调试用）。

### 6.6 `GET /api/v1/usage/today`（今日用量，v2.0）

鉴权：`X-Device-Id`（与 chat 相同）。按 **device_id** 聚合当日 `done` 状态的 `aivoice_chat_turn`：

```json
{
  "inputTokens": 1200,
  "outputTokens": 800,
  "cacheReadTokens": 50,
  "cacheWriteTokens": 10,
  "totalTokens": 2060,
  "estimatedCostUsd": 0.001234
}
```

### 6.7 `PATCH /api/v1/conversations/{id}` / `DELETE /api/v1/conversations/{id}`

PATCH 支持改名、改 model、archive；可带 `expectedVersion` 做乐观锁。DELETE 为软删（`status=deleted`）。

### 6.8 `POST /api/v1/agents/chat`（同步对话，v2.0）

#### 请求头

| Header | 必填 | 说明 |
| --- | :---: | --- |
| `Content-Type: application/json` | 是 | —— |
| `X-Device-Id` | `chat-auth-enabled=true` 时必填 | 外部设备 ID，即 provisioning 时的 deviceId；服务端按它路由到对应 Bridge |

#### 请求体

```json
{
  "message": "你好，介绍一下自己",
  "model": "openclaw",
  "systemPrompt": "你是一个简洁的中文助手",
  "temperature": 0.7,
  "conversationId": "8d1b1d2e-0000-4000-8000-000000000001",
  "clientMsgId": "msg-frontend-001"
}
```

`conversationId` 留空时自动创建新会话；`clientMsgId` 用于幂等防重试。v2.0 起服务端**只发当前句** + `user=aivoice:conv:{conversationId}`，历史由 OpenClaw 本机 session 维护；**聊天正文不落云**。

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | :---: | --- |
| `message` | string | 是 | `@NotBlank`，长度 ≤ 8000 |
| `model` | string | 否 | 留空使用 `openclaw.default-model` |
| `systemPrompt` | string | 否 | 留空使用内置默认人设 |
| `temperature` | number | 否 | OpenAI 兼容采样温度 |
| `conversationId` | UUID | 否 | 续聊会话 ID |
| `clientMsgId` | string | 否 | 幂等键；重试返回已有 turnId + usage（reply 需 App 本地缓存） |

#### 成功响应（HTTP 200）

```json
{
  "model": "openclaw",
  "reply": "你好，我是 AIVoice 助手……",
  "usage": {
    "inputTokens": 23,
    "outputTokens": 41,
    "cacheReadTokens": 0,
    "cacheWriteTokens": 0,
    "totalTokens": 64,
    "estimatedCostUsd": 0.000120
  },
  "conversationId": "8d1b1d2e-0000-4000-8000-000000000001",
  "turnId": "f47ac10b-58cc-4372-a567-0e02b2c3d479"
}
```

#### 错误响应（problem+json）

| HTTP | code | 触发场景 |
| --- | --- | --- |
| 400 | `DEVICE_ID_REQUIRED` | 缺 `X-Device-Id` 且 chat-auth 开启 |
| 400 | —— | Bean Validation 失败，body 含 `fieldErrors` |
| 403 | `DEVICE_NOT_FOUND` | deviceId 未在 `bridge_device` 表或 status≠active |
| 502 | —— | OpenClaw 上游 4xx/5xx |
| 503 | `BRIDGE_NOT_ONLINE` | 设备 Bridge 未连接 Relay |
| 503 | —— | Bridge 任务超时（`BRIDGE_TASK_TIMEOUT`） |

### 6.7 `POST /api/v1/agents/chat/stream`（SSE 流式）

请求体与 §6.6 完全一致；请求头同样需要 `X-Device-Id`。

#### 响应（HTTP 200，`Content-Type: text/event-stream`）

```
event: meta
data: {"conversationId":"...","turnId":"...","openclawSessionKey":"aivoice:conv:..."}

data: 你

data: 好

data: ，

data: 我是

data: AIVoice 助手

```

错误示例（会话不存在）：

```
event: error
data: {"code":400,"message":"会话不存在或已删除","data":null}

```

- 首帧 `event: meta` 携带 `conversationId` / `turnId` / `openclawSessionKey`（v2.0）
- 后续每条 `data:` 为 LLM 增量**纯文本**（服务端已解析 OpenClaw chunk JSON，只取 `choices[0].delta.content`；markdown 等格式保留在文本内）
- 服务端把上游 `data: [DONE]` 吸收掉，**客户端不会收到**
- 服务端不发 `id:`、`retry:` 等其它 SSE 字段
- 连接已建立后才出问题，服务端发送 **`event: error`** 帧，body 为 `ApiResponse` JSON，随后正常关闭连接
- 客户端断开（`IOException`）时静默 `complete()`，不下发 error 帧
- 连接尚未建立时（如 400 / 403 / 503）走 `ApiResponse` JSON，与同步端点一致

#### Python 调用示例

```python
import json
import requests

BE_URL = "https://api.aivoice.cloudzao.com/api/v1/agents/chat/stream"
HEADERS = {
    "Content-Type": "application/json",
    "Accept": "text/event-stream",
    "X-Device-Id": "SN-DEMO-001",
}

def stream_chat(text: str):
    with requests.post(BE_URL, json={"message": text}, headers=HEADERS,
                       stream=True, timeout=(5, 300)) as resp:
        resp.raise_for_status()
        for raw in resp.iter_lines(decode_unicode=False):
            if not raw or not raw.startswith(b"data:"):
                continue
            yield raw[len(b"data:"):].lstrip().decode("utf-8")

for piece in stream_chat("用户语音转出来的文本"):
    print(piece, end="", flush=True)
```

#### curl 调试

```powershell
curl -N -X POST http://127.0.0.1:8080/api/v1/agents/chat/stream `
     -H "Content-Type: application/json" `
     -H "Accept: text/event-stream" `
     -H "X-Device-Id: SN-DEMO-001" `
     -d '{\"message\":\"你好\"}'
```

`-N`（`--no-buffer`）让 curl 不缓冲输出，看得到逐字流式效果。

### 6.8 WebSocket `/api/v1/relay/bridge`（Bridge ↔ Relay）

**Bridge 内部协议**，对外仅作为契约说明。详细协议字段见 [§ 2.4](#24-架构-2relay--bridge云上服务端转发到用户本机-openclaw)。

握手示例（Bridge → Relay）：

```json
{
  "type": "bridge.hello",
  "ts": 1718000000000,
  "payload": {
    "bridgeId": "SN-DEMO-001",
    "token": "ock_<base64url>",
    "platform": "linux",
    "bridgeVersion": "0.0.1-SNAPSHOT",
    "localGatewayUrl": "http://127.0.0.1:18789",
    "capabilities": ["chat", "chat.stream", "models"]
  }
}
```

响应（Relay → Bridge）：

```json
{
  "type": "bridge.hello.ok",
  "ts": 1718000000010,
  "payload": {
    "sessionId": "f02a...",
    "serverTime": 1718000000010,
    "heartbeatIntervalSec": 30,
    "maxTaskTimeoutSec": 120
  }
}
```

### 6.9 `GET /actuator/health`

`management.endpoint.health.show-details=when-authorized`，未鉴权请求只返回 status。已鉴权（生产环境通常给 Actuator 单独的 basic auth 或 IP 白名单）返回：

```json
{
  "status": "UP",
  "components": {
    "db":     { "status": "UP" },
    "ping":   { "status": "UP" },
    "openclaw": {
      "status": "UP",
      "details": {
        "transport": "relay",
        "bridgeConnected": true,
        "onlineBridgeCount": 1,
        "latencyMs": 18,
        "responseSize": 384
      }
    },
    "relay": {
      "status": "UP",
      "details": {
        "bridgeConnected": true,
        "onlineBridgeCount": 1,
        "bridgeId": "SN-DEMO-001",
        "sessionId": "f02a...",
        "lastPongAt": "2026-06-15T12:35:01Z"
      }
    }
  }
}
```

### 6.10 Bridge 安装包静态资源

| 端点 | 用途 |
| --- | --- |
| `GET /static/bridge/install.sh` | Linux/macOS 一键安装脚本 |
| `GET /static/bridge/install.ps1` | Windows 一键安装脚本 |
| `GET /static/bridge/VERSION.txt` | 当前 Bridge 版本号 |
| `GET /static/bridge/aivoice-bridge.jar`（若上传） | Bridge 可执行 jar |

由 [BridgeStaticResourceConfig](../aivoice-app/src/main/java/com/cloudzao/aivoice/config/BridgeStaticResourceConfig.java) 映射本地目录，无需 Nginx 单独 location。

---

## 7. 单元 / 集成测试

### 7.1 OpenClawHttpClient（`transport=http`）

[OpenClawHttpClientTest.java](../aivoice-agent/src/test/java/com/cloudzao/aivoice/agent/llm/OpenClawHttpClientTest.java) 使用 Spring `MockRestServiceServer` 模拟上游，覆盖 5 个核心场景，**无需真实启动 OpenClaw Gateway**：

| 用例 | 目标 |
| --- | --- |
| `chatCompletion_returnsParsedResponse_on200` | happy path：Bearer Token、Content-Type、Usage 下划线字段正确反序列化 |
| `chatCompletion_throwsOpenClawException_on401` | 401 包装为 `OpenClawException`，保留 status 与 body |
| `chatCompletion_throws503_whenGatewayUnreachable` | `IOException("Connection refused")` 人为映射为 503 |
| `chatCompletionStream_emitsChunks_andCallsCompleteOnDone` | mock 多行 SSE（含 `[DONE]`）：`onContent` 按序、`onComplete` 调 1 次、`[DONE]` 不透传、`onError` 不触发 |
| `listModelsRaw_returnsRawJson_on200` | 健康探活返回原始 JSON 字符串 |

### 7.2 Relay / Bridge / Provisioning 模块

| 测试类 | 模块 | 覆盖场景 |
| --- | --- | --- |
| [RelayTaskDispatcherTest.java](../aivoice-relay/src/test/java/com/cloudzao/aivoice/relay/service/RelayTaskDispatcherTest.java) | aivoice-relay | 同步 result、流式 chunk/done、Bridge 离线 503、超时 |
| [OpenClawRelayClientTest.java](../aivoice-agent/src/test/java/com/cloudzao/aivoice/agent/llm/OpenClawRelayClientTest.java) | aivoice-agent | Mock `RelayTaskDispatcher` 验证 relay 客户端映射 |
| [LocalGatewayClientTest.java](../aivoice-bridge/src/test/java/com/cloudzao/aivoice/bridge/gateway/LocalGatewayClientTest.java) | aivoice-bridge | MockRestServiceServer 测 HTTP 同步与 SSE 流式 |
| [BridgeDeviceServiceTest.java](../aivoice-user/src/test/java/com/cloudzao/aivoice/user/service/BridgeDeviceServiceTest.java) | aivoice-user | `bindOnHello` 设备未注册/绑别人/激活已禁用设备等场景 |
| [DeviceIdNormalizerTest.java](../aivoice-user/src/test/java/com/cloudzao/aivoice/user/util/DeviceIdNormalizerTest.java) | aivoice-user | MAC 各格式 → `SN-HEX12`、非法 MAC |
| [DeviceBindServiceTest.java](../aivoice-user/src/test/java/com/cloudzao/aivoice/user/service/DeviceBindServiceTest.java) | aivoice-user | 首次绑定、重复绑定不轮换、跨 user 冲突、reset |

### 7.3 应用级集成测试（H2 PostgreSQL 模式）

| 测试类 | 覆盖场景 |
| --- | --- |
| [DeviceProvisioningIntegrationTest.java](../aivoice-app/src/test/java/com/cloudzao/aivoice/provisioning/DeviceProvisioningIntegrationTest.java) | 完整链路：登录 → JWT → provision device → API Key 校验 → Bridge hello 校验 |
| [DeviceBindIntegrationTest.java](../aivoice-app/src/test/java/com/cloudzao/aivoice/provisioning/DeviceBindIntegrationTest.java) | Mock `WeChatAuthClient`：C 端 bind 首次/重复/reset、非法 MAC、`DEVICE_ALREADY_BOUND`、`WECHAT_AUTH_FAILED` |
| [CorsIntegrationTest.java](../aivoice-app/src/test/java/com/cloudzao/aivoice/cors/CorsIntegrationTest.java) | 4 个 OPTIONS 预检场景：localhost 端口通配、恶意 origin 拒绝、精确域名、actuator 无 CORS |
| [AiVoiceApplicationTests.java](../aivoice-app/src/test/java/com/cloudzao/aivoice/AiVoiceApplicationTests.java) | Spring 上下文启动冒烟 |

H2 测试用 `aivoice-app/src/test/resources/schema.sql` 维护与生产同步的表结构；MyBatis-Plus 的 UUID 通过 `UuidTypeHandler` 全局注册即可。

---

## 8. 已知限制与后续规划

### 8.1 当前实现的边界

✅ **已落地**：

- 同步 + SSE 流式对话（`/chat`、`/chat/stream`）
- Relay + Bridge 反向连接架构（公网 wss，Bridge 主动出站）
- 服务端主动 heartbeat + Bridge 端主动 heartbeat 双向检测
- 设备 provisioning + API Key（SHA-256 哈希，仅一次返回明文）
- Bridge hello 鉴权（API Key + deviceId 绑定校验）
- Chat 端 `X-Device-Id` 守门 + 在线检测
- 管理端 Spring Security + JWT（`/api/v1/auth/login` + `/api/v1/admin/**`）
- PostgreSQL 持久化 + H2 集成测试
- Bridge 一键安装脚本 + 静态包目录
- 微信小程序 C 端 bind-and-provision（微信 code + MAC → SN-{} → apiKey + 安装命令）
- 统一 `{code, message, data}` JSON 响应信封
- Swagger UI + OpenAPI 3 文档

❌ **MVP 有意未做**：

- 无会话上下文（每次请求独立，不维护多轮对话历史）
- 无终端用户体系（仅 admin 一人；普通用户没有 `/api/v1/auth/register`）
- 无限流 / 熔断（仅依赖 task-timeout）
- 无计费 Kafka 事件（token usage 已落 `aivoice_chat_turn`，未发 Kafka）
- 无重试（上游 5xx 直接对外暴露）
- 无 admin 密码 hash（明文存配置，仅 MVP 简化）
- 无 API Key 范围 / 权限（一把 key 全局有效）
- 无多 Bridge 负载均衡（单 user 单 Bridge）

### 8.2 演进路线

| 阶段 | 目标 | 关键改动 |
| --- | --- | --- |
| **阶段四** | 终端用户体系 | `aivoice_user.password_hash` + `/api/v1/auth/register`；admin 密码改 bcrypt |
| **阶段五** | 本地 session + 云用量 | ✅ v2.0 已落地：OpenClaw `user=sessionKey` 续聊；`aivoice_chat_turn` 6 项 token + cost；`GET /usage/today`；删除云端正文与 messages API |
| **阶段六** | 计费 + 可观测性 | `OpenClawHttpClient` / `OpenClawRelayClient` 成功路径发 Kafka `usage_event`；接入 Prometheus + OpenTelemetry |
| **阶段七** | 弹性 | Resilience4j 熔断 / 重试 / 隔离舱；多 Gateway / 多 Bridge 负载均衡 |
| **阶段八** | 业务域扩展 | 新增 `aivoice-billing` / `aivoice-meeting` 等子模块，按域拆库 |

### 8.3 模块演进准则

- **新增业务域** → 新建子模块，根 `pom.xml` 加 `<module>`，不要在 `aivoice-agent` 里塞无关代码
- **跨域依赖** → 一律走接口（如 `DeviceOnlineChecker` 在 user 模块声明、relay 模块实现），禁止跨模块直接 `@Autowired` 实现类
- **配置项** → 统一沉到对应模块的 `@ConfigurationProperties`，杜绝在业务代码里 `@Value` 散落
- **异常处理** → 业务异常继承 `aivoice-common/exception` 下基类（或 `JwtAuthException` 等模块专用），由全局 handler / Security entrypoint 统一收口
- **DTO 隔离** → 对外 DTO（`controller/dto`）与上游协议 DTO（`llm/dto` / `relay/protocol`）必须分开，不共用类
- **DDL 双写** → 修改 `deploy/postgres/schema.sql` 时同步修改 `aivoice-app/src/test/resources/schema.sql`，否则集成测试与生产不一致

---

## 9. 文档维护

- 本文档与代码同步演进，每次完成一个阶段（如阶段二上线流式）需追加对应章节
- 涉及 OpenClaw 协议、Bridge 协议、鉴权链路变更时，须同步更新 `2.4 / 3.x / 6.x` 三处
- 新增模块时，须更新 `2.1 目录树` 与 `2.2 模块依赖关系` 图
- 新增配置项时，必须在 `§4` 对应小节加表格条目，**严禁让 yaml 配置只在代码里出现**

> **维护人**：cloudzao  
> **变更记录**：
>
> - 2026-06-11 v1.0 初版，覆盖 MVP 阶段一全链路
> - 2026-06-11 v1.1 接入 springdoc-openapi 2.8.17，控制器/DTO 全量注解化；新增 `4.3 OpenAPI 配置项`、`6.1 在线 OpenAPI 文档（Swagger UI）` 两节；`OpenApiConfig` 预留 `bearerAuth` 安全方案
> - 2026-06-12 v1.2 新增 `POST /api/v1/agents/chat/stream` SSE 流式端点；`ChatService` 抽出 `buildUpstreamRequest` 共用 helper；`OpenClawClient` 新增 `chatCompletionStream(...)` 回调式签名；新增 `AsyncConfig.chatStreamExecutor` 线程池
> - 2026-06-12 v1.3 尝试接入 Knife4j 后回滚；总结"修改任意子模块 pom 后必须先 install 再 spring-boot:run"铁律
> - 2026-06-12 v1.4 接入全局 CORS 处理：`CorsProperties` + `CorsConfig` + `aivoice.cors.*` 配置块 + `CorsIntegrationTest`
> - 2026-06-13 v1.5 架构 2：Relay + Bridge：新增 `aivoice-relay` + `aivoice-bridge` 两个模块；`openclaw.transport=http|relay`；Relay 协议 v1（`bridge.hello / task.chat / task.chunk / task.done / task.error / task.models`）；`RelayHealthIndicator` + `OpenClawHealthIndicator` relay 适配；Bridge 指数退避重连
> - 2026-06-13 v1.6 PostgreSQL 鉴权 + API Key 雏形：Flyway 初版迁移；`X-Api-Key` + `X-Device-Id` 双 header 鉴权方案（v1.7 已简化为 X-Device-Id 单 header）；`legacy-mode` 兜底保留全局 token
> - 2026-06-16 v1.9 多轮对话持久化 + device 级 API Key（方案 C）：
>   - 新增表 `aivoice_conversation` / `aivoice_message`；`bridge_api_key` 增加 `device_id NOT NULL` + partial unique `(device_id) WHERE status='active'`
>   - 新增 `ConversationService` / `MessageService` / `ContextWindowAssembler`；`ChatService` 支持 `conversationId` / `clientMsgId`；SSE 首帧 `event: meta`
>   - 新增 `ConversationController`（6 个 REST 端点）；Admin 废弃按 user 维度的 bridge-keys 端点，改为 `/admin/devices/{deviceId}/reset|revoke`
>   - `BridgeAuthService.authenticateHello` 改为 token+deviceId 联合校；`TaskChatPayload.history` 支持多轮上下文透传 Bridge
>   - 配置项 `aivoice.chat.history.*` / `aivoice.chat.title.*`；迁移脚本 `deploy/postgres/migrations/20260616_apikey_device.sql`
>   - **回退** v1.8 的 `/chat/stream` SSE 原样透传：恢复解析 OpenClaw chunk JSON 并只下发 `choices[0].delta.content` 纯文本，吸收 `[DONE]`
> - 2026-06-15 v1.7 **大版本同步**，文档与 v1.6 后续真实代码全面对齐：
>   - `aivoice-user` 模块从"空壳"演化为完整鉴权域：JWT（JJWT 0.12.6 + `aivoice.auth.jwt.*`）、Spring Security 双 SecurityFilterChain（admin/JWT + 其余 permitAll）、ProblemAuth* 401/403 problem+json
>   - 新增管理端接口：`POST /api/v1/auth/login`、`POST /api/v1/admin/bridge-keys`、`POST /api/v1/admin/bridge-keys/{userId}/reset`、`POST /api/v1/admin/devices/provision`
>   - **Chat 鉴权简化**：从 `X-Api-Key + X-Device-Id` 双 header 简化为**仅 `X-Device-Id`**；API Key 作用域收敛为 "Bridge hello + Admin provisioning 签发"
>   - `ApiKeyAuthFilter` 检查链：`X-Device-Id` → `bridge_device` 存在且 active → `DeviceOnlineChecker` 在线 → 写 `BridgeRoutingContext`
>   - 持久化：MyBatis-Plus 3.5.9（`BaseMapper` + `LambdaQueryWrapper`）；新增 `UuidTypeHandler`（PG `uuid` ↔ `java.util.UUID`）；Flyway 已移除，schema 改由 `deploy/postgres/schema.sql` **人工执行**（应用 `spring.sql.init.mode=never`）
>   - 表结构精简：`aivoice_user` / `bridge_api_key` / `bridge_device`；`device_id` 成主路由键，`bridge_id` / `mac` 仅 legacy 保留
>   - Bridge 端：`bridgeId` 字段废弃改为 `deviceId`；hello 携带 `platform / bridgeVersion / localGatewayUrl / capabilities` 等新字段；支持 `%LOCALAPPDATA%\AIVoice\bridge\config.json` 配置文件；`AIVOICE_DEVICE_ID` 必须显式提供，否则 fail-fast
>   - Relay 端：新增 `RelayHeartbeatService`（服务端主动 ping + stale 检测）、`RelayDeviceOnlineChecker` 实现 user 模块的接口、`LegacyChatRoutingFilter`（chat-auth 关闭时按"取第一个在线 Bridge"兜底）
>   - 协议：`bridge.hello.ok` 字段集 `sessionId / serverTime / heartbeatIntervalSec / maxTaskTimeoutSec`；`task.error` 新增 `code / upstreamStatus / upstreamBody`
>   - `aivoice-app` 新增 `SecurityConfig` + `BridgeStaticResourceConfig`（`/static/bridge/**` 直接由 Spring Boot 提供，无需 Nginx）；`AiVoiceApplication` 排除 `UserDetailsServiceAutoConfiguration`
>   - 配置全量更新：完整 `application.yaml` 含 `spring.datasource`、`mybatis-plus.*`、`server.forward-headers-strategy`、`aivoice.user.*`、`aivoice.auth.jwt.*`、`aivoice.auth.admin.*`、`aivoice.bridge-static.*`、`springdoc.default-server-url`
>   - 健康检查：`OpenClawHealthIndicator` relay 分支会先取一个 session 设置 `BridgeRoutingContext` 再跑 `task.models` 探活；`RelayHealthIndicator` 改为纯 session 检查（不跑探活任务）
>   - 部署：`deploy/postgres/schema.sql` + `deploy/postgres/docker-compose.yml` + `deploy/bridge/install.sh|ps1`（参数仅 `--api-key` + `--device-id`，Relay URL 内置）
>   - 测试：新增 `BridgeDeviceServiceTest`、`DeviceProvisioningIntegrationTest`
>   - 文档结构调整：§2 目录树重写、§2.4 协议章节完整化、§3 新增 §3.4 鉴权层 / §3.5 持久化层 / §3.9 Bridge 静态资源、§4 配置说明按域重排（4.1 PG / 4.2 OpenClaw / 4.3 Relay / 4.4 user 鉴权 / 4.5 bridge-static / 4.6 多环境 / 4.7 Swagger / 4.8 CORS / 4.9 Bridge 端）、§5 启动加入 PG 初始化与 `application-local.yaml` 复制、§6 接口契约新增 §6.2~6.5 admin/auth、§6.8 WebSocket、§6.10 静态资源，§7 测试列表补全 H2 集成测试，§8 已落地清单从"❌ 待办"翻新为"✅ 已完成"
> - 2026-06-16 v1.9.1 修复本地启动：`aivoice-app/pom.xml` 改为 `application-local.yaml` 进入 `target/classes`（IDE/spring-boot:run 可加载），仅 `maven-jar-plugin` 排除可部署 jar
> - 2026-06-17 v2.0 隐私优先架构：云不存聊天正文，OpenClaw 本机 session 续聊 + App 本地存正文；`aivoice_message` → `aivoice_chat_turn`（6 项 token + `estimated_cost_usd`）；`openclaw_session_key`；删除 `GET /conversations/{id}/messages`；新增 `GET /usage/today`；`ChatResponse.turnId` + 扩展 usage；流式末帧 usage 全链路打通；配置 `aivoice.usage.pricing.*`；迁移 `20260617_privacy_chat_turn.sql`
> - 2026-06-17 v2.0.1 补全小程序 C 端 bind-and-provision：`application.yaml` 恢复 `aivoice.wechat.*` / `aivoice.bridge-public.*`；文档 §3.4.7 / §4.4 / §6.3.1 / §7；`DeviceBindIntegrationTest` 增加 `DEVICE_ALREADY_BOUND` / `WECHAT_AUTH_FAILED` 场景
> - 2026-06-17 v2.0.2 SSE 流式错误可解析：`ChatService` 业务/上游异常经 `event:error` 返回 ProblemDetail JSON 后正常关闭连接，修复 `CONVERSATION_NOT_FOUND` 等在 `chat-stream` 线程未捕获的问题
> - 2026-06-17 v2.0.3 业务错误中文提示：新增 `BusinessErrorMessages`，同步 API 与 SSE `event:error` 的 `message` 统一为中文
> - 2026-06-17 v2.1 统一 JSON 响应信封：新增 `ApiResponse` / `ApiResponseBodyAdvice` / `ApiResponseWriter`；全部 `/api/v1/**` REST 成功/失败响应改为 `{code, message, data}`；SSE `event:error` 同步；替换 RFC 7807 problem+json
