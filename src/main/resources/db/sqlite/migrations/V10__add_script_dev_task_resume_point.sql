-- 断点续跑：环境/模型类失败时记录失败节点和可复用的修订。
-- 重试时从这里继续，不重新生成脚本；脚本缺陷、生成失败和取消任务不写这两个字段。
ALTER TABLE "script_dev_task" ADD COLUMN "resume_node" TEXT NULL;
ALTER TABLE "script_dev_task" ADD COLUMN "resume_revision_id" INTEGER NULL;
