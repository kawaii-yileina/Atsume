-- 模型调用审计：每次模型调用一行，保存完整请求消息、响应正文、思考内容、工具调用与真实用量。
-- 正文允许为空（调用失败时没有响应），但 status 必须写入终态，便于按失败类型排查。
CREATE TABLE IF NOT EXISTS "llm_call_log" (
    "id"                 INTEGER PRIMARY KEY AUTOINCREMENT,
    "scope_type"         VARCHAR(32)  NULL,
    "task_id"            INTEGER      NULL,
    "revision_id"        INTEGER      NULL,
    "round_no"           INTEGER      NULL,
    "step_id"            VARCHAR(64)  NULL,
    "session_key"        VARCHAR(128) NULL,
    "role"               VARCHAR(32)  NULL,
    "model"              VARCHAR(128) NULL,
    "status"             VARCHAR(32)  NOT NULL,
    "request_json"       TEXT         NOT NULL,
    "request_chars"      INTEGER      NULL,
    "response_text"      TEXT         NULL,
    "response_chars"     INTEGER      NULL,
    "response_thinking"  TEXT         NULL,
    "tool_calls_json"    TEXT         NULL,
    "finish_reason"      VARCHAR(64)  NULL,
    "error_type"         VARCHAR(128) NULL,
    "error_message"      TEXT         NULL,
    "tokens_input"       INTEGER      NULL,
    "tokens_output"      INTEGER      NULL,
    "tokens_total"       INTEGER      NULL,
    "tokens_cache_read"  INTEGER      NULL,
    "tokens_cache_write" INTEGER      NULL,
    "duration_ms"        INTEGER      NULL,
    "request_time"       TEXT         NOT NULL,
    "complete_time"      TEXT         NULL
);

-- 按任务、修订和会话回查是排查脚本生成与对话问题的主路径；时间索引用于保留期清理。
CREATE INDEX IF NOT EXISTS "idx_llm_call_task" ON "llm_call_log" ("task_id", "request_time");
CREATE INDEX IF NOT EXISTS "idx_llm_call_revision" ON "llm_call_log" ("revision_id");
CREATE INDEX IF NOT EXISTS "idx_llm_call_session" ON "llm_call_log" ("session_key", "request_time");
CREATE INDEX IF NOT EXISTS "idx_llm_call_time" ON "llm_call_log" ("request_time");
