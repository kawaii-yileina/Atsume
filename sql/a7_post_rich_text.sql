-- =====================================================
-- A7 帖子富文本
-- 将 post.content 从 TEXT 扩展为 MEDIUMTEXT，避免带媒体地址的富文本被截断。
-- 可重复执行。
-- =====================================================
USE nexus_search;

ALTER TABLE `post`
    MODIFY COLUMN `content` MEDIUMTEXT NOT NULL COMMENT '富文本内容';
