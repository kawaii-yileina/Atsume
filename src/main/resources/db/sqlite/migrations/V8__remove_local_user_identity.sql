-- 桌面版是单机单用户，服务端时期的账号、会话、归属和公开/私有模型全部移除。
-- 本脚本只改结构，不删除业务数据：收藏、进度、脚本、任务、修订、历史都会保留。
-- SQLite 的 DROP COLUMN 要求先删掉引用该列的索引，所以顺序是“删索引 -> 删列 -> 重建单用户索引”。

-- 1. 账号表本身没有存在意义，移除。
DROP TABLE IF EXISTS "user";

-- 2. 收藏：去掉用户维度，唯一键回到内容本身。
DROP INDEX IF EXISTS "uk_favorite_item_user_content";
DROP INDEX IF EXISTS "idx_favorite_item_user_type";
DROP INDEX IF EXISTS "idx_favorite_item_user_status";
ALTER TABLE "favorite_item" DROP COLUMN "user_id";
CREATE UNIQUE INDEX "uk_favorite_item_content"
    ON "favorite_item" ("content_type", "content_key");
CREATE INDEX "idx_favorite_item_type" ON "favorite_item" ("content_type");
CREATE INDEX "idx_favorite_item_status" ON "favorite_item" ("status");

-- 3. 观看进度：同上，一个内容只保留一条。
DROP INDEX IF EXISTS "uk_watch_progress_user_content";
DROP INDEX IF EXISTS "idx_watch_progress_user_update";
ALTER TABLE "watch_progress" DROP COLUMN "user_id";
CREATE UNIQUE INDEX "uk_watch_progress_content"
    ON "watch_progress" ("content_type", "content_key");
CREATE INDEX "idx_watch_progress_update" ON "watch_progress" ("update_time");

-- 4. 搜索历史：保留数据，按关键词和小时去重。
DROP INDEX IF EXISTS "uk_search_history";
ALTER TABLE "search_history" DROP COLUMN "user_id";
CREATE UNIQUE INDEX "uk_search_history_keyword_hour"
    ON "search_history" ("keyword", "hour_bucket");

-- 5. AI 会话：会话只属于本机，去掉用户列。
DROP INDEX IF EXISTS "idx_chat_session_user_id";
ALTER TABLE "chat_session" DROP COLUMN "user_id";

-- 6. 订阅：功能后续会开放，表保留，只去掉用户维度。
DROP INDEX IF EXISTS "uk_subscription_user_type_keyword";
DROP INDEX IF EXISTS "idx_subscription_user_unread";
ALTER TABLE "subscription" DROP COLUMN "user_id";
CREATE UNIQUE INDEX "uk_subscription_type_keyword"
    ON "subscription" ("search_type", "keyword");
CREATE INDEX "idx_subscription_unread" ON "subscription" ("new_count");

-- 7. 口味画像：单机只允许一份画像，用常量表达式唯一索引兜底。
DROP INDEX IF EXISTS "uk_taste_profile_user";
ALTER TABLE "taste_profile" DROP COLUMN "user_id";
CREATE UNIQUE INDEX "uk_taste_profile_singleton" ON "taste_profile" ((1));

-- 8. 旧推荐流：功能后续会开放，表保留，只去掉用户维度。
DROP INDEX IF EXISTS "uk_discovery_item";
DROP INDEX IF EXISTS "idx_discovery_item_user_status";
ALTER TABLE "discovery_item" DROP COLUMN "user_id";
CREATE UNIQUE INDEX "uk_discovery_item_keyword_key"
    ON "discovery_item" ("source_keyword", "content_key");
CREATE INDEX "idx_discovery_item_status" ON "discovery_item" ("status");

-- 9. 脚本归属和公开/私有：桌面版所有本机脚本都可用，两个概念一起删除。
DROP INDEX IF EXISTS "idx_script_source_owner";
DROP INDEX IF EXISTS "idx_script_source_visibility_status";
ALTER TABLE "script_source" DROP COLUMN "owner_user_id";
ALTER TABLE "script_source" DROP COLUMN "visibility";
CREATE INDEX "idx_script_source_status" ON "script_source" ("status");

DROP INDEX IF EXISTS "idx_script_dev_task_owner";
ALTER TABLE "script_dev_task" DROP COLUMN "owner_user_id";
ALTER TABLE "script_dev_task" DROP COLUMN "visibility";

DROP INDEX IF EXISTS "idx_script_revision_owner";
ALTER TABLE "script_revision" DROP COLUMN "owner_user_id";

-- 10. 站点凭据表改为真正的单用户表，避免留下误导性的 user_ 前缀。
DROP INDEX IF EXISTS "uk_user_source_credential_user_host";
ALTER TABLE "user_source_credential" RENAME TO "source_credential";
ALTER TABLE "source_credential" DROP COLUMN "user_id";
CREATE UNIQUE INDEX "uk_source_credential_host" ON "source_credential" ("host");

-- 11. 历史事件里的 ADMIN:<id> 已经没有意义，统一改成 SYSTEM；AI 事件保持原样。
UPDATE "script_revision_event" SET "actor" = 'SYSTEM' WHERE "actor" LIKE 'ADMIN:%';
