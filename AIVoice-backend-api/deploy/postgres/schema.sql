-- =============================================================================
-- AIVoice 数据库初始化脚本（PostgreSQL 16）
-- =============================================================================
--
-- 用法：
--   1. 用 postgres 超级用户连接到目标数据库（默认库名 aivoice）：
--        psql -h <host> -U postgres -d aivoice -f schema.sql
--      或在宝塔/pgAdmin 网页 SQL 控制台粘贴本文件内容执行。
--   2. 全部脚本可重复执行（使用 IF NOT EXISTS / IF EXISTS），重跑不会报错。
--   3. 应用侧 (aivoice-app) 不会自动迁移数据库；新增字段或表请追加到本文件，
--      并人工同步执行。
--
-- 角色约定：
--   - postgres：超级用户，仅在初始化时使用。
--   - aivoice ：业务运行账号，连接串中由 PG_USER / PG_PASSWORD 注入。
--
-- 执行前请先创建数据库和业务账号（仅首次部署需要）：
--   CREATE USER aivoice WITH PASSWORD '<your_strong_password>';
--   CREATE DATABASE aivoice OWNER aivoice;
-- =============================================================================


-- ---------- 1. 授权（确保 aivoice 账号能读写 public schema） ----------
GRANT CONNECT ON DATABASE aivoice TO aivoice;
GRANT ALL PRIVILEGES ON DATABASE aivoice TO aivoice;
GRANT USAGE, CREATE ON SCHEMA public TO aivoice;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO aivoice;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON SEQUENCES TO aivoice;


-- ---------- 2. 业务表 ----------

-- ---- 用户表 ----
-- 每个外部 deviceId 对应一条 aivoice_user 记录（设备 provisioning 时自动创建）
CREATE TABLE IF NOT EXISTS aivoice_user (
    id             UUID         PRIMARY KEY,                              -- 用户唯一 ID（UUID v4）
    display_name   VARCHAR(255),                                          -- 显示名，暂未启用，预留给后续多用户/账号体系
    wechat_openid  VARCHAR(64),                                         -- 微信小程序 openid；C 端 bind-and-provision 按此查/建用户
    wechat_unionid VARCHAR(64),                                         -- 微信 unionid；同主体多应用时可关联，可空
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP        -- 用户创建时间
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_aivoice_user_wechat_openid
    ON aivoice_user (wechat_openid) WHERE wechat_openid IS NOT NULL;


-- ---- API Key 表 ----
-- Bridge hello 握手 / 旧版 Chat API 的 X-Api-Key 都查这张表；只存 hash，不存明文
-- v1.8 起 key 升级为 device 级凭证（方案 C）：每条 key 必须明确归属一个 device_id
CREATE TABLE IF NOT EXISTS bridge_api_key (
    id          UUID         PRIMARY KEY,                               -- 主键 UUID
    user_id     UUID         NOT NULL REFERENCES aivoice_user (id),     -- 所属用户（外键 → aivoice_user.id）
    device_id   VARCHAR(64)  NOT NULL,                                  -- 该 key 签发给的唯一设备（与 bridge_device.device_id 业务对应；不做硬外键以便 device 删除后保留 key 审计）
    key_hash    VARCHAR(64)  NOT NULL,                                  -- API Key 的 SHA-256 哈希（64 位 hex）
    key_prefix  VARCHAR(16)  NOT NULL,                                  -- Key 前缀（如 ock_xxxxxxxx），用于人工识别与日志脱敏
    status      VARCHAR(16)  NOT NULL DEFAULT 'active',                 -- 状态：active=有效 / revoked=已吊销
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,        -- 签发时间
    revoked_at  TIMESTAMP                                               -- 吊销时间；NULL 表示当前有效
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_api_key_hash         ON bridge_api_key (key_hash);    -- hash 唯一，用于鉴权快速命中
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_prefix       ON bridge_api_key (key_prefix);  -- 前缀检索（管理后台展示）
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_user_id      ON bridge_api_key (user_id);     -- 按用户查全部 key
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_device_id    ON bridge_api_key (device_id);   -- 按设备查 key 历史
-- 同一 device 同一时刻只能存在一把 active key（partial unique index，把 service 层 revokeActiveKeys 假设上升到 DB 约束）
CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_api_key_device_active
    ON bridge_api_key (device_id) WHERE status = 'active';


-- ---- 设备表 ----
-- device_id 是外部唯一键（出厂 SN / 厂家 ID），bridge_id / mac 仅作 legacy 元数据保留
CREATE TABLE IF NOT EXISTS bridge_device (
    id           UUID         PRIMARY KEY,                              -- 主键 UUID
    user_id      UUID         NOT NULL REFERENCES aivoice_user (id),    -- 所属用户（外键 → aivoice_user.id）
    device_id    VARCHAR(64),                                           -- 外部设备 ID（主路由键，如出厂 SN，全局唯一）
    bridge_id    VARCHAR(64),                                           -- legacy：由 MAC 派生的 hw-xxxxxx 标识，兼容旧 Bridge
    mac          VARCHAR(32),                                           -- legacy：设备网卡 MAC 地址
    status       VARCHAR(16)  NOT NULL DEFAULT 'active',                -- 状态：active=有效 / disabled=已禁用
    last_seen_at TIMESTAMP,                                             -- 最近一次 Bridge hello 在线时间，用于在线检测
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP        -- 首次注册时间
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_device_device_id ON bridge_device (device_id);  -- deviceId 唯一，Chat API 路由命中
CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_device_bridge_id ON bridge_device (bridge_id);  -- legacy bridgeId 唯一
CREATE        INDEX IF NOT EXISTS idx_bridge_device_user_id   ON bridge_device (user_id);    -- 按用户查全部设备


-- ---- 会话表 ----
-- v2.0：会话元数据 + OpenClaw session key；聊天正文由 App 本地与 OpenClaw 本机维护
CREATE TABLE IF NOT EXISTS aivoice_conversation (
    id                   UUID         PRIMARY KEY,                              -- 会话唯一 ID（UUID v4）
    user_id              UUID         NOT NULL REFERENCES aivoice_user (id),    -- 所属用户（外键 → aivoice_user.id）
    device_id            VARCHAR(64),                                           -- 会话所属设备；列表与用量按 device 过滤
    openclaw_session_key VARCHAR(128) NOT NULL,                                 -- OpenClaw 路由键，格式 aivoice:conv:{id}
    title                VARCHAR(255),                                          -- 会话标题（首轮后异步生成，可被用户改名）
    model                VARCHAR(64),                                           -- 会话默认模型；NULL = 使用 openclaw.default-model
    system_prompt        TEXT,                                                  -- 会话默认 system prompt；NULL = 使用 ChatService 内置默认人设
    status               VARCHAR(16)  NOT NULL DEFAULT 'active',                -- 状态：active / archived / deleted（软删）
    last_message_at      TIMESTAMP,                                             -- 最近一次 chat 时间，列表按它倒序
    version              INTEGER      NOT NULL DEFAULT 0,                       -- 乐观锁版本号
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,       -- 会话创建时间
    updated_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP        -- 最近一次修改时间（应用层维护）
);

CREATE INDEX IF NOT EXISTS idx_aivoice_conversation_user_device_lastmsg
    ON aivoice_conversation (user_id, device_id, last_message_at DESC);
CREATE INDEX IF NOT EXISTS idx_aivoice_conversation_user_status
    ON aivoice_conversation (user_id, status);


-- ---- 对话轮次用量表 ----
-- v2.0：一次 /chat 调用一行；仅存 Token 明细与费用，不存聊天正文
CREATE TABLE IF NOT EXISTS aivoice_chat_turn (
    id                  UUID           PRIMARY KEY,
    conversation_id     UUID           NOT NULL REFERENCES aivoice_conversation (id),
    client_msg_id       VARCHAR(64),
    model               VARCHAR(64),
    input_tokens        INTEGER,
    output_tokens       INTEGER,
    cache_read_tokens   INTEGER,
    cache_write_tokens  INTEGER,
    total_tokens        INTEGER,
    estimated_cost_usd  NUMERIC(12, 6),
    status              VARCHAR(16)    NOT NULL DEFAULT 'done',
    error_code          VARCHAR(64),
    error_message       TEXT,
    created_at          TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at         TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_aivoice_chat_turn_conv_created
    ON aivoice_chat_turn (conversation_id, created_at);
CREATE UNIQUE INDEX IF NOT EXISTS idx_aivoice_chat_turn_conv_client_msg
    ON aivoice_chat_turn (conversation_id, client_msg_id) WHERE client_msg_id IS NOT NULL;


-- ---------- 3. 表 owner 修复（仅当表是用 postgres 超级用户建出来时需要） ----------
ALTER TABLE IF EXISTS aivoice_user         OWNER TO aivoice;
ALTER TABLE IF EXISTS bridge_api_key       OWNER TO aivoice;
ALTER TABLE IF EXISTS bridge_device        OWNER TO aivoice;
ALTER TABLE IF EXISTS aivoice_conversation OWNER TO aivoice;
ALTER TABLE IF EXISTS aivoice_chat_turn      OWNER TO aivoice;
GRANT ALL PRIVILEGES ON ALL TABLES    IN SCHEMA public TO aivoice;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO aivoice;


-- ---------- 4. 元数据注释（可在 pgAdmin / DBeaver 等 GUI 查看） ----------

COMMENT ON TABLE  aivoice_user                 IS 'AIVoice 用户表：每个外部 deviceId 对应一条记录（provisioning 时自动建）';
COMMENT ON COLUMN aivoice_user.id              IS '用户唯一 ID（UUID v4）';
COMMENT ON COLUMN aivoice_user.display_name    IS '显示名（暂未启用，预留给后续多账号体系）';
COMMENT ON COLUMN aivoice_user.wechat_openid    IS '微信小程序 openid；C 端 bind-and-provision 按此查/建用户';
COMMENT ON COLUMN aivoice_user.wechat_unionid   IS '微信 unionid；同主体多应用时可关联，可空';
COMMENT ON COLUMN aivoice_user.created_at      IS '用户创建时间';

COMMENT ON TABLE  bridge_api_key               IS 'Bridge / Chat API 鉴权用的 API Key 表，只存 SHA-256 哈希；v1.8 起为 device 级凭证（方案 C）';
COMMENT ON COLUMN bridge_api_key.id            IS '主键 UUID';
COMMENT ON COLUMN bridge_api_key.user_id       IS '所属用户（外键 → aivoice_user.id）';
COMMENT ON COLUMN bridge_api_key.device_id     IS '该 key 签发给的唯一设备（对应 bridge_device.device_id）；同一 device 同时只允许一把 active key';
COMMENT ON COLUMN bridge_api_key.key_hash      IS 'API Key 的 SHA-256 哈希（64 位 hex），不存明文';
COMMENT ON COLUMN bridge_api_key.key_prefix    IS 'Key 前缀（如 ock_xxxxxxxx），便于人工识别与日志脱敏';
COMMENT ON COLUMN bridge_api_key.status        IS '状态：active=有效 / revoked=已吊销';
COMMENT ON COLUMN bridge_api_key.created_at    IS '签发时间';
COMMENT ON COLUMN bridge_api_key.revoked_at    IS '吊销时间；NULL 表示当前有效';

COMMENT ON TABLE  bridge_device                IS '用户设备表：device_id 是 Chat API 路由的唯一键';
COMMENT ON COLUMN bridge_device.id             IS '主键 UUID';
COMMENT ON COLUMN bridge_device.user_id        IS '所属用户（外键 → aivoice_user.id）';
COMMENT ON COLUMN bridge_device.device_id      IS '外部设备 ID（主路由键，如出厂 SN / 厂家 ID，全局唯一）';
COMMENT ON COLUMN bridge_device.bridge_id      IS 'legacy：由 MAC 派生的 hw-xxxxxx 标识，兼容旧 Bridge';
COMMENT ON COLUMN bridge_device.mac            IS 'legacy：设备网卡 MAC 地址';
COMMENT ON COLUMN bridge_device.status         IS '状态：active=有效 / disabled=已禁用';
COMMENT ON COLUMN bridge_device.last_seen_at   IS '最近一次 Bridge hello 在线时间，用于在线检测';
COMMENT ON COLUMN bridge_device.created_at     IS '首次注册时间';

COMMENT ON TABLE  aivoice_conversation                       IS '用户对话会话表（v2.0）：元数据 + OpenClaw session key；正文不落云';
COMMENT ON COLUMN aivoice_conversation.id                    IS '会话 ID（UUID v4）';
COMMENT ON COLUMN aivoice_conversation.user_id               IS '所属用户（外键 → aivoice_user.id）';
COMMENT ON COLUMN aivoice_conversation.device_id             IS '会话所属 device_id；用量与列表按设备过滤';
COMMENT ON COLUMN aivoice_conversation.openclaw_session_key  IS 'OpenClaw 路由键（aivoice:conv:{id}）';
COMMENT ON COLUMN aivoice_conversation.title                 IS '会话标题（首轮异步生成，可改名）';
COMMENT ON COLUMN aivoice_conversation.model                 IS '会话默认模型；NULL = openclaw.default-model';
COMMENT ON COLUMN aivoice_conversation.system_prompt         IS '会话默认 system prompt';
COMMENT ON COLUMN aivoice_conversation.status                IS '生命周期：active / archived / deleted（软删）';
COMMENT ON COLUMN aivoice_conversation.last_message_at       IS '最近一次 chat 时间';
COMMENT ON COLUMN aivoice_conversation.version                 IS '乐观锁版本号';
COMMENT ON COLUMN aivoice_conversation.created_at            IS '会话创建时间';
COMMENT ON COLUMN aivoice_conversation.updated_at            IS '最近一次会话级修改时间';

COMMENT ON TABLE  aivoice_chat_turn                            IS '对话轮次用量表（v2.0）：一次 /chat 一行，仅存 Token 明细';
COMMENT ON COLUMN aivoice_chat_turn.id                       IS '轮次 ID（UUID v4）';
COMMENT ON COLUMN aivoice_chat_turn.conversation_id          IS '所属会话';
COMMENT ON COLUMN aivoice_chat_turn.client_msg_id            IS '前端幂等键';
COMMENT ON COLUMN aivoice_chat_turn.model                    IS '实际响应模型';
COMMENT ON COLUMN aivoice_chat_turn.input_tokens             IS 'INPUT token 数';
COMMENT ON COLUMN aivoice_chat_turn.output_tokens            IS 'OUTPUT token 数';
COMMENT ON COLUMN aivoice_chat_turn.cache_read_tokens        IS 'CACHE READ token 数';
COMMENT ON COLUMN aivoice_chat_turn.cache_write_tokens       IS 'CACHE WRITE token 数';
COMMENT ON COLUMN aivoice_chat_turn.total_tokens             IS '总 Token 数';
COMMENT ON COLUMN aivoice_chat_turn.estimated_cost_usd       IS '估算费用（USD）';
COMMENT ON COLUMN aivoice_chat_turn.status                   IS 'generating / done / aborted / error';
COMMENT ON COLUMN aivoice_chat_turn.error_code               IS '失败原因码';
COMMENT ON COLUMN aivoice_chat_turn.error_message            IS '失败描述（不含用户聊天正文）';
COMMENT ON COLUMN aivoice_chat_turn.created_at               IS '轮次创建时间';
COMMENT ON COLUMN aivoice_chat_turn.finished_at              IS '轮次结束时间';
