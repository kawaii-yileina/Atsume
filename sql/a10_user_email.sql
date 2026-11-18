-- =====================================================
-- A10 用户邮箱登录：email 字段与唯一索引（可重复执行）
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
    'user',
    'email',
    'VARCHAR(128) NULL COMMENT ''邮箱'' AFTER `user_account`'
);

SET @has_email_index = (
    SELECT COUNT(1) FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'user'
      AND index_name = 'uk_user_email'
);
SET @email_index_ddl = IF(
    @has_email_index = 0,
    'ALTER TABLE `user` ADD UNIQUE KEY `uk_user_email` (`email`)',
    'SELECT 1'
);
PREPARE email_index_stmt FROM @email_index_ddl;
EXECUTE email_index_stmt;
DEALLOCATE PREPARE email_index_stmt;

DROP PROCEDURE IF EXISTS nexus_add_column_if_missing;
