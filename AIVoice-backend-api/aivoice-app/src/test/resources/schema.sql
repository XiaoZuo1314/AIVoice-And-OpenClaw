-- 测试用 schema（H2 PostgreSQL mode 兼容）。
-- Spring Boot 检测到 embedded 数据源后会自动执行 classpath:schema.sql。
-- 表结构与字段含义必须与 deploy/postgres/schema.sql 保持一致，新增字段两处同步。

-- ---- 用户表 ----
CREATE TABLE IF NOT EXISTS aivoice_user (
    id           UUID         PRIMARY KEY,                              -- 用户唯一 ID（UUID v4）
    display_name VARCHAR(255),                                          -- 显示名（暂未启用，预留）
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP        -- 创建时间
);

-- ---- API Key 表 ----
CREATE TABLE IF NOT EXISTS bridge_api_key (
    id          UUID         PRIMARY KEY,                               -- 主键 UUID
    user_id     UUID         NOT NULL REFERENCES aivoice_user (id),     -- 所属用户（外键）
    key_hash    VARCHAR(64)  NOT NULL,                                  -- API Key 的 SHA-256 哈希
    key_prefix  VARCHAR(16)  NOT NULL,                                  -- Key 前缀（ock_xxxx）
    status      VARCHAR(16)  NOT NULL DEFAULT 'active',                 -- active=有效 / revoked=已吊销
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,        -- 签发时间
    revoked_at  TIMESTAMP                                               -- 吊销时间（NULL=有效）
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_api_key_hash    ON bridge_api_key (key_hash);
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_prefix  ON bridge_api_key (key_prefix);
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_user_id ON bridge_api_key (user_id);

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
