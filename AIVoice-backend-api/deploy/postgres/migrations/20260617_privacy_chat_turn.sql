-- =============================================================================
-- 一次性迁移：v2.0 隐私架构 —— 去掉云端正文，改为 chat_turn 用量表
-- =============================================================================
--
-- 用法：
--   psql -h <host> -U postgres -d aivoice -f migrations/20260617_privacy_chat_turn.sql
--
-- 可重复执行（IF NOT EXISTS / IF EXISTS）。
-- =============================================================================

-- 1. conversation 增加 openclaw_session_key
ALTER TABLE aivoice_conversation
    ADD COLUMN IF NOT EXISTS openclaw_session_key VARCHAR(128);

UPDATE aivoice_conversation
SET openclaw_session_key = 'aivoice:conv:' || id::text
WHERE openclaw_session_key IS NULL;

ALTER TABLE aivoice_conversation
    ALTER COLUMN openclaw_session_key SET NOT NULL;

-- 2. 新建 chat_turn 表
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

-- 3. 从旧 message 表迁移 assistant 行的 token（content 丢弃）
INSERT INTO aivoice_chat_turn (
    id, conversation_id, client_msg_id, model,
    input_tokens, output_tokens, total_tokens,
    status, error_code, error_message, created_at, finished_at
)
SELECT
    id, conversation_id, client_msg_id, model,
    prompt_tokens, completion_tokens, total_tokens,
    status, error_code, error_message, created_at, finished_at
FROM aivoice_message
WHERE role = 'assistant'
  AND NOT EXISTS (SELECT 1 FROM aivoice_chat_turn t WHERE t.id = aivoice_message.id);

-- 4. 删除旧表
DROP TABLE IF EXISTS aivoice_message;

-- 5. 索引调整
DROP INDEX IF EXISTS idx_aivoice_conversation_user_lastmsg;
CREATE INDEX IF NOT EXISTS idx_aivoice_conversation_user_device_lastmsg
    ON aivoice_conversation (user_id, device_id, last_message_at DESC);

ALTER TABLE IF EXISTS aivoice_chat_turn OWNER TO aivoice;
