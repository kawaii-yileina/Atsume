-- 修复脚本任务需要记录“要修哪一份脚本”，按名称定位原脚本，避免只靠地址匹配。
ALTER TABLE "script_dev_task" ADD COLUMN "source_script_name" TEXT NULL;
