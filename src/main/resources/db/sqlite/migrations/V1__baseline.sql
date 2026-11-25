-- 桌面版 SQLite 基线结构（V1）。
-- 这里必须保持“最初建库时”的结构，后续变更一律新增 V2、V3 脚本，
-- 不能直接改本文件，否则新库和旧库会走到两条不同的结构上。
-- 设计约束：
-- 1. 使用 TEXT 保存时间，由 MyBatis 自动填充，不再依赖 MySQL 的 ON UPDATE。
-- 2. SQLite 索引名是全库唯一的，所以索引统一带表名前缀。
-- 3. 逻辑删除字段保持 is_delete，和实体及 MyBatis-Plus 全局配置一致。

CREATE TABLE IF NOT EXISTS "user" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_account" TEXT NOT NULL,
    "user_name" TEXT NULL,
    "user_avatar" TEXT NULL,
    "user_profile" TEXT NULL,
    "user_role" TEXT NOT NULL DEFAULT 'user',
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "is_delete" INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_user_account" ON "user" ("user_account");

CREATE TABLE IF NOT EXISTS "search_history" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_id" INTEGER NOT NULL,
    "keyword" TEXT NOT NULL,
    "hour_bucket" TEXT NOT NULL DEFAULT (strftime('%Y-%m-%d %H:00:00', 'now', 'localtime')),
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_search_history" ON "search_history" ("user_id", "keyword", "hour_bucket");
CREATE INDEX IF NOT EXISTS "idx_search_history_update_time" ON "search_history" ("update_time");

CREATE TABLE IF NOT EXISTS "chat_session" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "session_key" TEXT NOT NULL,
    "user_id" INTEGER NULL,
    "title" TEXT NULL,
    "memory_state" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "is_delete" INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_chat_session_key" ON "chat_session" ("session_key");
CREATE INDEX IF NOT EXISTS "idx_chat_session_user_id" ON "chat_session" ("user_id");

CREATE TABLE IF NOT EXISTS "chat_message" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "session_key" TEXT NOT NULL,
    "role" TEXT NOT NULL,
    "content" TEXT NOT NULL,
    "blocks" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE INDEX IF NOT EXISTS "idx_chat_message_session_key" ON "chat_message" ("session_key");

CREATE TABLE IF NOT EXISTS "favorite_item" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_id" INTEGER NOT NULL,
    "content_type" TEXT NOT NULL,
    "source" TEXT NOT NULL,
    "content_key" TEXT NOT NULL,
    "title" TEXT NOT NULL,
    "cover_url" TEXT NULL,
    "detail_url" TEXT NULL,
    "tags" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "is_delete" INTEGER NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_favorite_item_user_content"
    ON "favorite_item" ("user_id", "content_type", "content_key");
CREATE INDEX IF NOT EXISTS "idx_favorite_item_user_type"
    ON "favorite_item" ("user_id", "content_type");

CREATE TABLE IF NOT EXISTS "subscription" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_id" INTEGER NOT NULL,
    "search_type" TEXT NOT NULL,
    "keyword" TEXT NOT NULL,
    "new_count" INTEGER NOT NULL DEFAULT 0,
    "last_seen_keys" TEXT NULL,
    "last_sync_time" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_subscription_user_type_keyword"
    ON "subscription" ("user_id", "search_type", "keyword");
CREATE INDEX IF NOT EXISTS "idx_subscription_user_unread" ON "subscription" ("user_id", "new_count");

CREATE TABLE IF NOT EXISTS "taste_profile" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_id" INTEGER NOT NULL,
    "tags_json" TEXT NULL,
    "keywords_json" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_taste_profile_user" ON "taste_profile" ("user_id");

CREATE TABLE IF NOT EXISTS "discovery_item" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_id" INTEGER NOT NULL,
    "search_type" TEXT NOT NULL,
    "content_key" TEXT NOT NULL,
    "title" TEXT NULL,
    "cover_url" TEXT NULL,
    "detail_url" TEXT NULL,
    "source" TEXT NULL,
    "tags_json" TEXT NULL,
    "source_keyword" TEXT NULL,
    "status" TEXT NOT NULL DEFAULT 'pending',
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_discovery_item"
    ON "discovery_item" ("user_id", "source_keyword", "content_key");
CREATE INDEX IF NOT EXISTS "idx_discovery_item_user_status"
    ON "discovery_item" ("user_id", "status");

CREATE TABLE IF NOT EXISTS "script_dev_task" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "task_no" TEXT NOT NULL,
    "owner_user_id" INTEGER NOT NULL,
    "kind" TEXT NOT NULL,
    "target_url" TEXT NULL,
    "requirement" TEXT NULL,
    "visibility" TEXT NOT NULL DEFAULT 'PRIVATE',
    "status" TEXT NOT NULL DEFAULT 'QUEUED',
    "stage" TEXT NULL,
    "round_no" INTEGER NOT NULL DEFAULT 0,
    "error_message" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_script_dev_task_no" ON "script_dev_task" ("task_no");
CREATE INDEX IF NOT EXISTS "idx_script_dev_task_owner"
    ON "script_dev_task" ("owner_user_id", "create_time");
CREATE INDEX IF NOT EXISTS "idx_script_dev_task_status" ON "script_dev_task" ("status");

CREATE TABLE IF NOT EXISTS "script_revision" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "task_id" INTEGER NOT NULL,
    "script_name" TEXT NOT NULL,
    "owner_user_id" INTEGER NOT NULL,
    "kind" TEXT NOT NULL,
    "content" TEXT NOT NULL,
    "meta_json" TEXT NULL,
    "round_no" INTEGER NOT NULL DEFAULT 1,
    "static_status" TEXT NULL,
    "static_json" TEXT NULL,
    "ai_review_status" TEXT NULL,
    "ai_review_json" TEXT NULL,
    "test_status" TEXT NULL,
    "test_json" TEXT NULL,
    "quality_status" TEXT NULL,
    "quality_json" TEXT NULL,
    "status" TEXT NOT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE INDEX IF NOT EXISTS "idx_script_revision_task_round"
    ON "script_revision" ("task_id", "round_no");
CREATE INDEX IF NOT EXISTS "idx_script_revision_owner"
    ON "script_revision" ("owner_user_id", "create_time");
CREATE INDEX IF NOT EXISTS "idx_script_revision_status" ON "script_revision" ("status");

CREATE TABLE IF NOT EXISTS "script_source" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "script_name" TEXT NOT NULL,
    "search_type" TEXT NOT NULL,
    "display_name" TEXT NULL,
    "description" TEXT NULL,
    "source_url" TEXT NULL,
    "owner_user_id" INTEGER NULL,
    "visibility" TEXT NOT NULL DEFAULT 'PRIVATE',
    "status" TEXT NOT NULL DEFAULT 'ACTIVE',
    "active_revision_id" INTEGER NULL,
    "content" TEXT NOT NULL,
    "checksum" TEXT NULL,
    "requires_auth" INTEGER NOT NULL DEFAULT 0,
    "allowed_hosts" TEXT NULL,
    "filters" TEXT NULL,
    "failure_count" INTEGER NOT NULL DEFAULT 0,
    "last_reload_time" TEXT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_script_source_name" ON "script_source" ("script_name");
CREATE INDEX IF NOT EXISTS "idx_script_source_visibility_status"
    ON "script_source" ("visibility", "status");
CREATE INDEX IF NOT EXISTS "idx_script_source_owner" ON "script_source" ("owner_user_id");
CREATE INDEX IF NOT EXISTS "idx_script_source_search_type" ON "script_source" ("search_type");

CREATE TABLE IF NOT EXISTS "script_revision_event" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "revision_id" INTEGER NOT NULL,
    "round_no" INTEGER NULL,
    "event_type" TEXT NOT NULL,
    "actor" TEXT NULL,
    "status" TEXT NULL,
    "summary" TEXT NULL,
    "detail_json" TEXT NULL,
    "model" TEXT NULL,
    "tokens" INTEGER NULL,
    "duration_ms" INTEGER NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE INDEX IF NOT EXISTS "idx_script_revision_event_revision"
    ON "script_revision_event" ("revision_id", "round_no");
CREATE INDEX IF NOT EXISTS "idx_script_revision_event_type"
    ON "script_revision_event" ("event_type");

CREATE TABLE IF NOT EXISTS "user_source_credential" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_id" INTEGER NOT NULL,
    "host" TEXT NOT NULL,
    "script_name" TEXT NULL,
    "credential_cipher" TEXT NOT NULL,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_user_source_credential_user_host"
    ON "user_source_credential" ("user_id", "host");

CREATE TABLE IF NOT EXISTS "llm_config" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "role" TEXT NOT NULL,
    "base_url" TEXT NOT NULL,
    "api_key_cipher" TEXT NULL,
    "model" TEXT NOT NULL,
    "temperature" NUMERIC NOT NULL DEFAULT 0.20,
    "max_tokens" INTEGER NOT NULL DEFAULT 4096,
    "timeout_seconds" INTEGER NOT NULL DEFAULT 120,
    "enabled" INTEGER NOT NULL DEFAULT 1,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_llm_config_role" ON "llm_config" ("role");

CREATE TABLE IF NOT EXISTS "egress_allowlist" (
    "id" INTEGER PRIMARY KEY,
    "hosts" TEXT NOT NULL,
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);

CREATE TABLE IF NOT EXISTS "watch_progress" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "user_id" INTEGER NOT NULL,
    "content_type" TEXT NOT NULL,
    "content_key" TEXT NOT NULL,
    "title" TEXT NOT NULL,
    "cover_url" TEXT NULL,
    "detail_url" TEXT NULL,
    "source_name" TEXT NULL,
    "unit_index" INTEGER NULL,
    "unit_title" TEXT NULL,
    "unit_url" TEXT NULL,
    "position_seconds" INTEGER NOT NULL DEFAULT 0,
    "duration_seconds" INTEGER NOT NULL DEFAULT 0,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_watch_progress_user_content"
    ON "watch_progress" ("user_id", "content_type", "content_key");
CREATE INDEX IF NOT EXISTS "idx_watch_progress_user_update"
    ON "watch_progress" ("user_id", "update_time");
