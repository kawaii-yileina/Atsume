-- =====================================================
-- A5 搜索历史与热词（需求 R10）
-- 库名：nexus_search
-- 说明：用户搜索历史按"用户 + 关键词 + 小时"去重，同一小时重复搜索只刷新时间；
--       历史属于可重建数据，删除走物理删除（不设 is_delete）；
--       热词与相关搜索均由本表聚合得出，不额外维护统计表。
-- =====================================================
USE nexus_search;

CREATE TABLE IF NOT EXISTS `search_history`
(
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT       NOT NULL COMMENT '用户 id（历史仅本人可见）',
    `keyword`     VARCHAR(100) NOT NULL COMMENT '搜索词（去空白后落库，最长 100 字）',
    `hour_bucket` DATETIME     NOT NULL DEFAULT (DATE_FORMAT(NOW(), '%Y-%m-%d %H:00:00')) COMMENT '按小时去重的时间桶',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次搜索时间',
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最近搜索时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_search_history` (`user_id`, `keyword`, `hour_bucket`),
    KEY `idx_update_time` (`update_time`)
) ENGINE = InnoDB COMMENT '用户搜索历史表';
