-- 测试用 schema（H2 PostgreSQL mode 兼容）。
-- Spring Boot 检测到 embedded 数据源后会自动执行 classpath:schema.sql。
-- 表结构与字段含义必须与 deploy/postgres/schema.sql 保持一致，新增字段两处同步。
--
-- 兼容性差异（H2 PG mode 不支持 PG partial index 的 WHERE 子句）：
-- - PG 生产库的 `WHERE status = 'active'` / `WHERE client_msg_id IS NOT NULL` 在 H2 上
--   写为完整 UNIQUE，由 service 层在写入时显式撤销旧 active 来保证业务约束。
--   纯测试场景下不会出现违例。

-- ---- 用户表 ----
CREATE TABLE IF NOT EXISTS aivoice_user (
    id             UUID         PRIMARY KEY,                              -- 用户唯一 ID（UUID v4）
    display_name   VARCHAR(255),                                          -- 显示名（暂未启用，预留）
    wechat_openid  VARCHAR(64),                                         -- 微信小程序 openid
    wechat_unionid VARCHAR(64),                                         -- 微信 unionid（可空）
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP        -- 创建时间
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_aivoice_user_wechat_openid ON aivoice_user (wechat_openid);

-- ---- API Key 表（v1.8 起 device 级凭证）----
CREATE TABLE IF NOT EXISTS bridge_api_key (
    id          UUID         PRIMARY KEY,                               -- 主键 UUID
    user_id     UUID         NOT NULL REFERENCES aivoice_user (id),     -- 所属用户（外键）
    device_id   VARCHAR(64)  NOT NULL,                                  -- 签发给的唯一设备
    key_hash    VARCHAR(64)  NOT NULL,                                  -- API Key 的 SHA-256 哈希
    key_prefix  VARCHAR(16)  NOT NULL,                                  -- Key 前缀（ock_xxxx）
    status      VARCHAR(16)  NOT NULL DEFAULT 'active',                 -- active=有效 / revoked=已吊销
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,        -- 签发时间
    revoked_at  TIMESTAMP                                               -- 吊销时间（NULL=有效）
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_api_key_hash      ON bridge_api_key (key_hash);
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_prefix    ON bridge_api_key (key_prefix);
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_user_id   ON bridge_api_key (user_id);
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_device_id ON bridge_api_key (device_id);
-- NOTE: PG 生产库为 partial unique (device_id) WHERE status='active'；H2 不支持，靠 service 兜底

-- ---- 设备表 ----
CREATE TABLE IF NOT EXISTS bridge_device (
    id           UUID         PRIMARY KEY,                              -- 主键 UUID
    user_id      UUID         NOT NULL REFERENCES aivoice_user (id),    -- 所属用户（外键）
    device_id    VARCHAR(64),                                           -- 外部设备 ID（主路由键，如 SN）
    bridge_id    VARCHAR(64),                                           -- legacy：MAC 派生 hw-xxxxxx
    mac          VARCHAR(32),                                           -- legacy：设备 MAC 地址
    status       VARCHAR(16)  NOT NULL DEFAULT 'active',                -- active=有效 / disabled=已禁用
    last_seen_at TIMESTAMP,                                             -- 最近 hello 在线时间
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP        -- 首次注册时间
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_device_device_id ON bridge_device (device_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_device_bridge_id ON bridge_device (bridge_id);
CREATE        INDEX IF NOT EXISTS idx_bridge_device_user_id   ON bridge_device (user_id);

-- ---- 会话表（v2.0）----
CREATE TABLE IF NOT EXISTS aivoice_conversation (
    id                   UUID         PRIMARY KEY,
    user_id              UUID         NOT NULL REFERENCES aivoice_user (id),
    device_id            VARCHAR(64),
    openclaw_session_key VARCHAR(128) NOT NULL,
    title                VARCHAR(255),
    model                VARCHAR(64),
    system_prompt        TEXT,
    status               VARCHAR(16)  NOT NULL DEFAULT 'active',
    last_message_at      TIMESTAMP,
    version              INTEGER      NOT NULL DEFAULT 0,
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_aivoice_conversation_user_device_lastmsg
    ON aivoice_conversation (user_id, device_id, last_message_at DESC);
CREATE INDEX IF NOT EXISTS idx_aivoice_conversation_user_status
    ON aivoice_conversation (user_id, status);

-- ---- 对话轮次用量表（v2.0）----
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
    estimated_cost_usd  DECIMAL(12, 6),
    status              VARCHAR(16)    NOT NULL DEFAULT 'done',
    error_code          VARCHAR(64),
    error_message       TEXT,
    created_at          TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at         TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_aivoice_chat_turn_conv_created
    ON aivoice_chat_turn (conversation_id, created_at);
-- NOTE: PG 生产库为 partial unique (conversation_id, client_msg_id) WHERE client_msg_id IS NOT NULL
