# AIVoice

[Java](https://openjdk.org/projects/jdk/21/)
[Spring Boot](https://spring.io/projects/spring-boot)
[PostgreSQL](https://www.postgresql.org/)
[License](#license)

> **AIVoice** 让用户的本机 LLM 算力通过云端 Server 中继，安全、低延迟地服务于其手机 / 移动端。
>
> 用户在本机运行 [OpenClaw](https://yoooclaw.com) Gateway，本仓库提供：
>
> - 云端 Server（聚合 API、JWT 鉴权、设备 provisioning、Relay WebSocket Hub）
> - 用户本机 Bridge 客户端（驻留进程，反向连接到 Server，把任务转发给本机 OpenClaw Gateway）
> - 一键安装脚本与部署工具

---

## 1. 系统架构

```mermaid
flowchart LR
    App["移动 App / curl<br/>X-Device-Id: SN-xxx"]
    Server["AIVoice Server<br/>Spring Boot · 18080"]
    Bridge["AIVoice Bridge<br/>用户本机 · 常驻进程"]
    Gateway["OpenClaw Gateway<br/>127.0.0.1:18789"]
    PG[("PostgreSQL<br/>用户 / 设备 / API Key")]

    App  -- "HTTPS POST /api/v1/agents/chat" --> Server
    Server -- "JWT / X-Device-Id 鉴权"          --> PG
    Server <-- "WebSocket Relay"                 --> Bridge
    Bridge -- "HTTP /v1/chat/completions"       --> Gateway
    Gateway -- "底层 LLM" --> Gateway
```



**核心特性**


| 能力               | 说明                                                                         |
| ---------------- | -------------------------------------------------------------------------- |
| 设备级路由            | 客户端只携 `X-Device-Id`（出厂 SN），Server 据此找到对应用户 + 在线 Bridge                     |
| 一站式 provisioning | `POST /api/v1/admin/devices/provision` 输入 deviceId，自动建用户、签发 `ock_` API Key |
| 双向 Relay         | Server↔Bridge 走 WebSocket，支持 SSE 流式响应、心跳、断线重连                              |
| 多 transport      | `OPENCLAW_TRANSPORT=relay`（生产）/ `http`（本机调试直连 Gateway）                     |
| 安全外部化            | 所有密码 / token 不入仓库，由 `application-local.yaml` 或环境变量注入                       |


---

## 2. 多模块结构


| 模块               | 职责                                                             |
| ---------------- | -------------------------------------------------------------- |
| `aivoice-common` | 公共配置、异常、`BridgeRoutingContext`                                 |
| `aivoice-user`   | JWT 鉴权、admin API、API Key / 设备实体与服务、X-Device-Id Filter          |
| `aivoice-agent`  | `/api/v1/agents/chat`、`/chat/stream`，OpenClaw HTTP / Relay 客户端 |
| `aivoice-relay`  | WebSocket Hub、Bridge 协议（hello / task / chunk / done）、SSE 解析    |
| `aivoice-bridge` | 独立可执行 jar，部署在用户本机，反向连接 Server 并转发到本机 Gateway                   |
| `aivoice-app`    | 启动聚合：`AiVoiceApplication`、`SecurityConfig`、Spring Security 装配 |


依赖关系：`app → user → relay → common`，`agent → relay → common`，`bridge → relay → common`。

---

## 3. 技术栈

- **Java 21** · Spring Boot 3.5.15 · Maven 多模块
- **Spring Security** + JWT（管理员）+ 自定义 Filter（设备级 chat 鉴权）
- **MyBatis-Plus 3.5.9** + **PostgreSQL 16**（schema 由运维手动执行 [`deploy/postgres/schema.sql`](deploy/postgres/schema.sql)）
- **Spring WebFlux SSE**（流式 chat）
- **springdoc-openapi 2.8.17**（Swagger UI 自动文档）

---

## 4. 快速开始

### 4.1 前置依赖


| 工具         | 版本                                           |
| ---------- | -------------------------------------------- |
| JDK        | 21                                           |
| Maven      | 3.9+（或用项目 wrapper `./mvnw`）                  |
| PostgreSQL | 16（本地用 `deploy/postgres/docker-compose.yml`） |
| OpenClaw   | 客户端机器需安装并能 `openclaw doctor` 通过              |


### 4.2 启动本地 PostgreSQL

```bash
cd deploy/postgres
echo 'POSTGRES_PASSWORD=your_strong_pwd' > .env
docker compose up -d
```

### 4.3 配置本地敏感凭据

复制本地配置模板并填真值：

```bash
cp aivoice-app/src/main/resources/application-local.yaml.example \
   aivoice-app/src/main/resources/application-local.yaml
# 编辑 application-local.yaml，填:
#   spring.datasource.password
#   aivoice.auth.jwt.secret      (≥32 bytes, 用 `openssl rand -hex 32`)
#   aivoice.auth.admin.password
```

### 4.4 启动 Server

```bash
./mvnw -DskipTests install
cd aivoice-app && ../mvnw spring-boot:run
```

启动后：

- API：[http://127.0.0.1:8080](http://127.0.0.1:8080)
- Swagger：[http://127.0.0.1:8080/swagger-ui.html](http://127.0.0.1:8080/swagger-ui.html)
- Actuator：[http://127.0.0.1:8080/actuator/health](http://127.0.0.1:8080/actuator/health)

> **多模块铁律**：每次修改子模块 `pom.xml` 后必须先 `./mvnw -DskipTests install`，
> 否则 `spring-boot:run` 会从本地仓库读到旧 pom，新依赖不会进 classpath。

### 4.5 用户本机部署 Bridge

在用户机器上一行命令安装：

```bash
curl -fsSL http://YOUR-SERVER:18080/static/bridge/install.sh | \
  bash -s -- --api-key ock_xxx --device-id SN-001
```

脚本会自动：下载 jar → 读取 `~/.openclaw` Gateway Token → 写 `~/.aivoice/bridge/config.json` →
注册 systemd user service → 启动并轮询直到 hello 成功。

Windows 对应 PowerShell 版本：`install.ps1`。

---

## 5. 主要 API


| 方法   | 路径                                         | 鉴权            | 说明                            |
| ---- | ------------------------------------------ | ------------- | ----------------------------- |
| POST | `/api/v1/auth/login`                       | 无             | 管理员登录，返回 Bearer JWT           |
| POST | `/api/v1/admin/devices/provision`          | JWT (ADMIN)   | 输入 deviceId，签发 `ock_` API Key |
| POST | `/api/v1/admin/bridge-keys`                | JWT (ADMIN)   | 给 userId 创建 API Key           |
| POST | `/api/v1/admin/bridge-keys/{userId}/reset` | JWT (ADMIN)   | 轮换某用户的 API Key                |
| POST | `/api/v1/agents/chat`                      | `X-Device-Id` | 同步对话                          |
| POST | `/api/v1/agents/chat/stream`               | `X-Device-Id` | SSE 流式对话                      |


完整契约（含请求 / 响应示例）见 Swagger UI。

---

## 6. 配置说明

### 6.1 配置加载顺序

Spring Boot 自动按 profile 合并：

```text
application.yaml          ← 入库，仅占位符 ${VAR}，不含真值
application-local.yaml    ← 本地，gitignore；profile=local 时自动加载
环境变量 / systemd EnvironmentFile  ← 生产，覆盖一切
```

### 6.2 关键环境变量


| 变量                       | 说明                        | 必填  |
| ------------------------ | ------------------------- | --- |
| `PG_PASSWORD`            | PostgreSQL `aivoice` 用户密码 | ✅   |
| `AIVOICE_JWT_SECRET`     | JWT 签名密钥（≥32 bytes）       | ✅   |
| `AIVOICE_ADMIN_PASSWORD` | 管理员登录密码                   | ✅   |
| `OPENCLAW_GATEWAY_TOKEN` | 仅 `transport=http` 时需要    | 视情况 |
| `OPENCLAW_TRANSPORT`     | `relay`（默认）/ `http`       | —   |
| `SERVER_PORT`            | 默认 8080                   | —   |
| `SPRING_PROFILES_ACTIVE` | 默认 `local`，生产建议 `prod`    | —   |


完整列表见 [aivoice-app/src/main/resources/application.yaml](aivoice-app/src/main/resources/application.yaml)
与 [deploy/server/env.example](deploy/server/env.example)。

---

## 7. 生产部署

### 7.1 打包

```powershell
# Windows
.\deploy\package.ps1

# Linux / macOS
./deploy/package.sh
```

产出物：

- `deploy/server/aivoice-app.jar` — 服务器 jar
- `deploy/aivoice-server-*.zip` — 服务器一键部署包（含 jar + start/stop/env.example）
- `deploy/artifacts/bridge/install.{sh,ps1}` — 用户安装脚本（已注入公网地址）

### 7.2 服务器侧

1. 上传 `deploy/aivoice-server-*.zip` 到服务器，解压
2. `cp env.example env.sh`，填真值，`source env.sh`
3. `./start.sh` 启动；`./stop.sh` 停止
4. `nginx-static-bridge.conf.example` 是把 Bridge 安装脚本暴露给公网的 Nginx 参考配置

### 7.3 数据库初始化

应用启动**不会自动迁移数据库**，schema 由运维一次性执行：

```bash
psql -h <host> -U postgres -d aivoice -f deploy/postgres/schema.sql
```

- 脚本可重复执行（全部使用 `IF NOT EXISTS`）
- 后续新增字段/表请追加到本文件并人工同步执行
- 宝塔 / pgAdmin 网页 SQL 控制台粘贴本文件内容亦可

---

## 8. 开发指引

### 8.1 运行测试

```bash
./mvnw test
```

测试使用 H2 内存数据库（`aivoice-app/src/test/resources/application.yaml`），与生产 PostgreSQL 隔离。

### 8.2 代码风格

- 包结构：`com.cloudzao.aivoice.<module>.<layer>`
- 实体使用 MyBatis-Plus `@TableName`，UUID 列必走 `UuidTypeHandler`
- 异常返回统一走 `GlobalExceptionHandler` → RFC 7807 `application/problem+json`

### 8.3 提交规范

```text
feat:   新功能
fix:    bug 修复
chore:  构建 / 配置 / 依赖
refactor: 不改变外部行为的重构
docs:   文档
test:   测试
```

---

## 9. 文档

- [AIVoice 后端实现说明](docs/AIVoice%20%E5%90%8E%E7%AB%AF%E5%AE%9E%E7%8E%B0%E8%AF%B4%E6%98%8E.md) — 链路、协议、迁移记录
- [YoooClaw C·ONE 仿制产品架构设计文档](docs/YoooClaw%20C%C2%B7ONE%20%E4%BB%BF%E5%88%B6%E4%BA%A7%E5%93%81%E6%9E%B6%E6%9E%84%E8%AE%BE%E8%AE%A1%E6%96%87%E6%A1%A3.md) — 顶层架构与产品形态
- Swagger UI（运行时）— `<host>/swagger-ui.html`

---

## 10. 路线图

- MVP：客户端 → Server → 本机 OpenClaw 全链路打通
- JWT 管理员鉴权 + 设备级 chat 鉴权
- 设备一站式 provisioning
- Server↔Bridge WebSocket Relay（含 SSE）
- 用户登录与多设备管理
- 计费与配额
- 录音转写、会议总结等业务域

---

## License

Proprietary © cloudzao. 暂未开源，仅授权内部使用。如需商用授权请联系作者。