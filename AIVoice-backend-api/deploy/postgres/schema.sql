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
    id           UUID         PRIMARY KEY,                              -- 用户唯一 ID（UUID v4）
    display_name VARCHAR(255),                                          -- 显示名，暂未启用，预留给后续多用户/账号体系
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP        -- 用户创建时间
);


-- ---- API Key 表 ----
-- Bridge hello 握手 / 旧版 Chat API 的 X-Api-Key 都查这张表；只存 hash，不存明文
CREATE TABLE IF NOT EXISTS bridge_api_key (
    id          UUID         PRIMARY KEY,                               -- 主键 UUID
    user_id     UUID         NOT NULL REFERENCES aivoice_user (id),     -- 所属用户（外键 → aivoice_user.id）
    key_hash    VARCHAR(64)  NOT NULL,                                  -- API Key 的 SHA-256 哈希（64 位 hex）
    key_prefix  VARCHAR(16)  NOT NULL,                                  -- Key 前缀（如 ock_xxxxxxxx），用于人工识别与日志脱敏
    status      VARCHAR(16)  NOT NULL DEFAULT 'active',                 -- 状态：active=有效 / revoked=已吊销
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,        -- 签发时间
    revoked_at  TIMESTAMP                                               -- 吊销时间；NULL 表示当前有效
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_api_key_hash    ON bridge_api_key (key_hash);    -- hash 唯一，用于鉴权快速命中
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_prefix  ON bridge_api_key (key_prefix);  -- 前缀检索（管理后台展示）
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_user_id ON bridge_api_key (user_id);     -- 按用户查全部 key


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


-- ---------- 3. 表 owner 修复（仅当表是用 postgres 超级用户建出来时需要） ----------
ALTER TABLE IF EXISTS aivoice_user   OWNER TO aivoice;
ALTER TABLE IF EXISTS bridge_api_key OWNER TO aivoice;
ALTER TABLE IF EXISTS bridge_device  OWNER TO aivoice;
GRANT ALL PRIVILEGES ON ALL TABLES    IN SCHEMA public TO aivoice;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO aivoice;


-- ---------- 4. 元数据注释（可在 pgAdmin / DBeaver 等 GUI 查看） ----------

COMMENT ON TABLE  aivoice_user                 IS 'AIVoice 用户表：每个外部 deviceId 对应一条记录（provisioning 时自动建）';
COMMENT ON COLUMN aivoice_user.id              IS '用户唯一 ID（UUID v4）';
COMMENT ON COLUMN aivoice_user.display_name    IS '显示名（暂未启用，预留给后续多账号体系）';
COMMENT ON COLUMN aivoice_user.created_at      IS '用户创建时间';

COMMENT ON TABLE  bridge_api_key               IS 'Bridge / Chat API 鉴权用的 API Key 表，只存 SHA-256 哈希';
COMMENT ON COLUMN bridge_api_key.id            IS '主键 UUID';
COMMENT ON COLUMN bridge_api_key.user_id       IS '所属用户（外键 → aivoice_user.id）';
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
