-- 分页验收结果单独落库：工坊需要把“通过/未验证/失败”和沙箱实测分开显示，
-- 也便于时间线引用具体现象（重复条数、期望起始条数）。
ALTER TABLE "script_revision" ADD COLUMN "pagination_status" TEXT NULL;
ALTER TABLE "script_revision" ADD COLUMN "pagination_json" TEXT NULL;
