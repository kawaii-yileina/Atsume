-- 来源健康：以脚本名为键，内置源和数据库源共用一份运行记录。
-- 不写入 script_source，是因为内置源没有数据库行，且运行指标不应与脚本管理字段混在一起。
CREATE TABLE IF NOT EXISTS "script_source_health" (
    "script_name" TEXT NOT NULL PRIMARY KEY,
    "search_failure_count" INTEGER NOT NULL DEFAULT 0,
    "detail_failure_count" INTEGER NOT NULL DEFAULT 0,
    "playback_failure_count" INTEGER NOT NULL DEFAULT 0,
    "last_success_time" TEXT NULL,
    "last_search_failure_time" TEXT NULL,
    "last_failure_time" TEXT NULL,
    "last_failure_stage" TEXT NULL,
    "last_failure_kind" TEXT NULL,
    "last_failure_reason" TEXT NULL,
    "last_verification_time" TEXT NULL,
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
