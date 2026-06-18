-- 微信小程序用户身份字段（C 端 bind-and-provision）
ALTER TABLE aivoice_user ADD COLUMN IF NOT EXISTS wechat_openid VARCHAR(64);
ALTER TABLE aivoice_user ADD COLUMN IF NOT EXISTS wechat_unionid VARCHAR(64);

CREATE UNIQUE INDEX IF NOT EXISTS idx_aivoice_user_wechat_openid
    ON aivoice_user (wechat_openid) WHERE wechat_openid IS NOT NULL;

COMMENT ON COLUMN aivoice_user.wechat_openid IS '微信小程序 openid；C 端 bind-and-provision 按此查/建用户';
COMMENT ON COLUMN aivoice_user.wechat_unionid IS '微信 unionid；同主体多应用时可关联，可空';
