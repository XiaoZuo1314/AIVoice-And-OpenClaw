-- =============================================================================
-- 一次性迁移：bridge_api_key 升级为 device 级凭证（方案 C，v1.8）
-- =============================================================================
--
-- 仅供已经存在线上数据的 PG 库一次性执行。本仓库的 `schema.sql` 已是终态，
-- 全新部署只需 `psql -f schema.sql` 一次即可，不需要本脚本。
--
-- 用法：
--   psql -h <host> -U postgres -d aivoice -f migrations/20260616_apikey_device.sql
--
-- 前置假设（按本仓库代码截至 v1.7 的实际行为）：
--   - 每个 aivoice_user 名下最多挂 1 个 bridge_device（provisionDevice 路径只建一条）
--   - 每个 aivoice_user 名下同一时刻最多 1 把 active key（revokeActiveKeys 兜底）
-- 如果你的数据库不满足这两条假设，请先人工核对脏数据再跑本脚本。
--
-- 本脚本可重复执行（IF NOT EXISTS / 幂等 UPDATE）。
-- =============================================================================


-- ---- 1. 新增列（nullable，给 backfill 留余地）----
ALTER TABLE bridge_api_key
    ADD COLUMN IF NOT EXISTS device_id VARCHAR(64);


-- ---- 2. 按 user → device 1:1 关系回填 ----
-- LIMIT 1 是为了应对"一 user 多 device"的极少数情况（取最早注册的设备）。
-- 若你的库确实存在一 user 多 device，请在跑这条之前人工梳理并 UPDATE 到目标 device。
UPDATE bridge_api_key b
SET device_id = (
    SELECT d.device_id
    FROM bridge_device d
    WHERE d.user_id = b.user_id
      AND d.device_id IS NOT NULL
    ORDER BY d.created_at
    LIMIT 1
)
WHERE b.device_id IS NULL;


-- ---- 3. 校验：所有 active key 都已绑定 device_id ----
DO $$
DECLARE orphan_cnt INTEGER;
BEGIN
    SELECT COUNT(*) INTO orphan_cnt
    FROM bridge_api_key
    WHERE device_id IS NULL AND status = 'active';
    IF orphan_cnt > 0 THEN
        RAISE EXCEPTION 'Backfill incomplete: % active key(s) still have NULL device_id, please reconcile manually before re-running this migration', orphan_cnt;
    END IF;
END $$;


-- ---- 4. 已撤销但 device_id 仍为 NULL 的 key 用占位符填上，使 NOT NULL 约束可加 ----
-- 这些是历史孤儿 key（revoke 时 user 已无设备记录），保留只为审计。
UPDATE bridge_api_key
SET device_id = '__legacy_unknown__'
WHERE device_id IS NULL;


-- ---- 5. 上 NOT NULL 约束 ----
ALTER TABLE bridge_api_key
    ALTER COLUMN device_id SET NOT NULL;


-- ---- 6. 索引（与 schema.sql 终态保持一致）----
CREATE        INDEX IF NOT EXISTS idx_bridge_api_key_device_id
    ON bridge_api_key (device_id);
CREATE UNIQUE INDEX IF NOT EXISTS idx_bridge_api_key_device_active
    ON bridge_api_key (device_id) WHERE status = 'active';


-- ---- 7. 列注释同步 ----
COMMENT ON COLUMN bridge_api_key.device_id IS
    '该 key 签发给的唯一设备（对应 bridge_device.device_id）；同一 device 同时只允许一把 active key';
