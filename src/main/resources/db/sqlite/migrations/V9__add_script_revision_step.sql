-- 通用步骤结果表：一轮修订内每个步骤一行。
-- 同一修订内步骤重复执行时覆盖原行并递增 attempt_no，完整执行历史仍由 script_revision_event 保留。
-- 旧的按检查项分列字段（static_* / ai_review_* / test_* / pagination_* / quality_*）本期继续写入，
-- 等前端改造完成后再统一移除。
CREATE TABLE IF NOT EXISTS "script_revision_step" (
    "id" INTEGER PRIMARY KEY AUTOINCREMENT,
    "revision_id" INTEGER NOT NULL,
    "step_id" TEXT NOT NULL,
    "step_name" TEXT NOT NULL,
    "status" TEXT NOT NULL,
    "summary" TEXT NULL,
    "detail_json" TEXT NULL,
    "duration_ms" INTEGER NULL,
    "attempt_no" INTEGER NOT NULL DEFAULT 1,
    "round_no" INTEGER NOT NULL DEFAULT 1,
    "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
    "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_script_revision_step_revision_step"
    ON "script_revision_step" ("revision_id", "step_id");
CREATE INDEX IF NOT EXISTS "idx_script_revision_step_revision_round"
    ON "script_revision_step" ("revision_id", "round_no");
