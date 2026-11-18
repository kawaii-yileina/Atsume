-- =====================================================
-- A11 私聊消息持久化
-- =====================================================
USE nexus_search;

CREATE TABLE IF NOT EXISTS `private_message`
(
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `message_id`   VARCHAR(64)  NOT NULL COMMENT '消息唯一 ID',
    `from_user_id` BIGINT       NOT NULL COMMENT '发送者',
    `to_user_id`   BIGINT       NOT NULL COMMENT '接收者',
    `content`      VARCHAR(2000) NOT NULL COMMENT '正文',
    `type`         VARCHAR(32)  NOT NULL DEFAULT 'TEXT' COMMENT '消息类型',
    `is_read`      TINYINT      NOT NULL DEFAULT 0 COMMENT '是否已读',
    `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
    `is_delete`    TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_message_id` (`message_id`),
    KEY `idx_to_read` (`to_user_id`, `is_read`, `create_time`),
    KEY `idx_from_to` (`from_user_id`, `to_user_id`, `id`)
) ENGINE = InnoDB COMMENT '私聊消息';
