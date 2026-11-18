-- =====================================================
-- A8 微服务 schema 剩余字段对齐（可重复执行）
-- 目标库：nexus_search
-- 说明：
--   1. 补齐旧库已有的 post_thumb.is_delete、post_favour.is_delete
--   2. 补齐旧库已有的 script_source.checksum
--   3. script_runtime 不恢复，脚本统一由 script_source 管理
-- =====================================================
USE nexus_search;

DROP PROCEDURE IF EXISTS nexus_add_column_if_missing;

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

DELIMITER ;

CALL nexus_add_column_if_missing(
    'post_thumb',
    'is_delete',
    'TINYINT NOT NULL DEFAULT 0 COMMENT ''逻辑删除'' AFTER `update_time`'
);

CALL nexus_add_column_if_missing(
    'post_favour',
    'is_delete',
    'TINYINT NOT NULL DEFAULT 0 COMMENT ''逻辑删除'' AFTER `update_time`'
);

CALL nexus_add_column_if_missing(
    'script_source',
    'checksum',
    'VARCHAR(64) NULL COMMENT ''SHA-256 checksum'' AFTER `content`'
);

DROP PROCEDURE IF EXISTS nexus_add_column_if_missing;
