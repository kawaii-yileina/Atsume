-- =====================================================
-- A1 增补：AI 会话 + 跨源收藏（追加执行于 nexus_search 库）
-- =====================================================
USE nexus_search;

-- AI 会话表
CREATE TABLE IF NOT EXISTS `chat_session`
(
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `session_key`   VARCHAR(64)  NOT NULL COMMENT '会话标识（前端生成的 UUID）',
    `user_id`       BIGINT       NULL COMMENT '归属用户（匿名会话为空）',
    `title`         VARCHAR(128) NULL COMMENT '会话标题（取首条消息摘要）',
    `memory_state`  MEDIUMTEXT   NULL COMMENT 'Agent 记忆序列化状态（ChatMemoryStore 快照）',
    `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `is_delete`     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_session_key` (`session_key`),
    KEY `idx_user_id` (`user_id`)
) ENGINE = InnoDB COMMENT 'AI 会话表';

-- 会话消息表（UI 展示 + 审计；Agent 记忆本体在 chat_session.memory_state）
CREATE TABLE IF NOT EXISTS `chat_message`
(
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `session_key` VARCHAR(64)  NOT NULL COMMENT '会话标识',
    `role`        VARCHAR(16)  NOT NULL COMMENT 'user/ai',
    `content`     MEDIUMTEXT   NOT NULL COMMENT '消息内容',
    `blocks`      MEDIUMTEXT   NULL COMMENT 'AI 消息附带结果块 JSON',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_session_key` (`session_key`)
) ENGINE = InnoDB COMMENT 'AI 会话消息表';

-- 跨源收藏表：album/illustration/post/user/web 等内容统一沉淀
CREATE TABLE IF NOT EXISTS `favorite_item`
(
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT       NOT NULL COMMENT '归属用户',
    `content_type` VARCHAR(32) NOT NULL COMMENT '内容类型（post/album/illustration/web/user/picture）',
    `source`      VARCHAR(32)  NOT NULL COMMENT '来源标识（nexus/cosplaytele/danbooru...）',
    `content_key` VARCHAR(512) NOT NULL COMMENT '来源内容唯一键（帖子id / 外站详情URL）',
    `title`       VARCHAR(256) NOT NULL COMMENT '标题',
    `cover_url`   VARCHAR(1024) NULL COMMENT '封面',
    `detail_url`  VARCHAR(1024) NULL COMMENT '原始链接',
    `tags`        VARCHAR(1024) NULL COMMENT '统一标签 json 数组（异站 tag 归一后）',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `is_delete`   TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_content` (`user_id`, `content_type`, `content_key`(255)),
    KEY `idx_user_type` (`user_id`, `content_type`)
) ENGINE = InnoDB COMMENT '跨源收藏表';
