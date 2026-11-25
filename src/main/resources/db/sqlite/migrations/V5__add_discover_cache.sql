-- 发现页缓存：放送表和本季热门的原始数据落在本地，关掉应用后仍然可看。
-- last_error 只在最近一次刷新失败时写入，成功后清空，用来区分“数据旧”和“连不上”。
CREATE TABLE IF NOT EXISTS "discover_cache" (
    "cache_key" TEXT PRIMARY KEY,
    "payload_json" TEXT NOT NULL DEFAULT '',
    "fetched_at" TEXT NULL,
    "expires_at" TEXT NULL,
    "last_error" TEXT NULL
);
