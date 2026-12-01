-- 记录每次模型调用的真实用量分项，便于按任务核算成本和验证缓存命中。
ALTER TABLE "script_revision_event" ADD COLUMN "tokens_input" INTEGER NULL;
ALTER TABLE "script_revision_event" ADD COLUMN "tokens_output" INTEGER NULL;
ALTER TABLE "script_revision_event" ADD COLUMN "tokens_cache_read" INTEGER NULL;
ALTER TABLE "script_revision_event" ADD COLUMN "tokens_cache_write" INTEGER NULL;
