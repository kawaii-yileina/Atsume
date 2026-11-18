-- =====================================================
-- A6 微服务 schema 对齐脚本（可重复执行）
-- 目标库：nexus_search
-- 修复：
--   1. search_history 增加 hour_bucket，唯一键改为 user_id + keyword + hour_bucket
--   2. discovery_item 唯一键改为 user_id + source_keyword + content_key
-- 说明：单体不再保留 script_runtime 运行态副本，脚本统一落 script_source。
-- =====================================================
USE nexus_search;

DROP PROCEDURE IF EXISTS nexus_add_column_if_missing;
DROP PROCEDURE IF EXISTS nexus_drop_index_if_exists;
DROP PROCEDURE IF EXISTS nexus_add_index_if_missing;

DELIMITER $$

CREATE PROCEDURE nexus_add_column_if_missing(
    IN p_table VARCHAR(64),
    IN p_column VARCHAR(64),
    IN p_definition TEXT
)
BEGIN
    IF NOT EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = p_table
          AND column_name = p_column
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

CREATE PROCEDURE nexus_drop_index_if_exists(
    IN p_table VARCHAR(64),
    IN p_index VARCHAR(64)
)
BEGIN
    IF EXISTS(
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND table_name = p_table
          AND index_name = p_index
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` DROP INDEX `', p_index, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

CREATE PROCEDURE nexus_add_index_if_missing(
    IN p_table VARCHAR(64),
    IN p_index VARCHAR(64),
    IN p_definition TEXT
)
BEGIN
    IF NOT EXISTS(
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND table_name = p_table
          AND index_name = p_index
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD ', p_definition);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

DELIMITER ;

CALL nexus_add_column_if_missing(
    'search_history',
    'hour_bucket',
    'DATETIME NOT NULL DEFAULT (DATE_FORMAT(NOW(), ''%Y-%m-%d %H:00:00'')) COMMENT ''按小时去重的时间桶'' AFTER `keyword`'
);

UPDATE search_history
SET hour_bucket = DATE_FORMAT(update_time, '%Y-%m-%d %H:00:00');

CALL nexus_drop_index_if_exists('search_history', 'uk_user_keyword');
CALL nexus_add_index_if_missing(
    'search_history',
    'uk_search_history',
    'UNIQUE KEY `uk_search_history` (`user_id`, `keyword`, `hour_bucket`)'
);

UPDATE discovery_item
SET source_keyword = ''
WHERE source_keyword IS NULL;

CALL nexus_drop_index_if_exists('discovery_item', 'uk_user_key');
CALL nexus_add_index_if_missing(
    'discovery_item',
    'uk_discovery',
    'UNIQUE KEY `uk_discovery` (`user_id`, `source_keyword`, `content_key`(180))'
);

DROP PROCEDURE IF EXISTS nexus_add_column_if_missing;
DROP PROCEDURE IF EXISTS nexus_drop_index_if_exists;
DROP PROCEDURE IF EXISTS nexus_add_index_if_missing;
