-- 脚本源码历史：手动编辑、AI 启用、回退都先留一份旧内容，改坏了可以退回上一版。
-- 只记录内容本体，不记录代理开关等无关注释变化；每个源最多保留最近 20 份。
CREATE TABLE IF NOT EXISTS "script_source_history" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "source_id" INTEGER NOT NULL,
    "script_name" TEXT NOT NULL,
    "content" TEXT NOT NULL,
    "note" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);

CREATE INDEX IF NOT EXISTS "idx_script_source_history_source"
    ON "script_source_history" ("source_id", "id" DESC);
