-- =====================================================
-- NexusSearch 建表脚本（MySQL 8.x）
-- 库名：nexus_search
-- 所有表统一包含 create_time / update_time / is_delete
-- =====================================================
CREATE DATABASE IF NOT EXISTS nexus_search DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE nexus_search;

-- 用户表
CREATE TABLE IF NOT EXISTS `user`
(
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_account`  VARCHAR(64)  NOT NULL COMMENT '账号',
    `email`         VARCHAR(128) NULL COMMENT '邮箱',
    `user_password` VARCHAR(512) NOT NULL COMMENT '密码（BCrypt）',
    `user_name`     VARCHAR(64)  NULL COMMENT '昵称',
    `user_avatar`   VARCHAR(1024) NULL COMMENT '头像',
    `user_profile`  VARCHAR(512) NULL COMMENT '简介',
    `user_role`     VARCHAR(16)  NOT NULL DEFAULT 'user' COMMENT '角色：user/admin',
    `unionid`       VARCHAR(64)  NULL COMMENT 'GitHub openid',
    `create_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `is_delete`     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_account` (`user_account`),
    UNIQUE KEY `uk_user_email` (`email`),
    KEY `idx_unionid` (`unionid`)
) ENGINE = InnoDB COMMENT '用户表';

-- 帖子表
CREATE TABLE IF NOT EXISTS `post`
(
    `id`           BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `title`        VARCHAR(128)  NOT NULL COMMENT '标题',
    `content`      MEDIUMTEXT    NOT NULL COMMENT '富文本内容',
    `tags`         VARCHAR(512)  NULL COMMENT '标签（json 数组字符串）',
    `user_id`      BIGINT        NOT NULL COMMENT '作者 id',
    `thumb_count`  BIGINT        NOT NULL DEFAULT 0 COMMENT '点赞数',
    `favour_count` BIGINT        NOT NULL DEFAULT 0 COMMENT '收藏数',
    `create_time`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `is_delete`    TINYINT       NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_update_time` (`update_time`)
) ENGINE = InnoDB COMMENT '帖子表';

-- 帖子点赞表
CREATE TABLE IF NOT EXISTS `post_thumb`
(
    `id`          BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `post_id`     BIGINT   NOT NULL COMMENT '帖子 id',
    `user_id`     BIGINT   NOT NULL COMMENT '用户 id',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `is_delete`   TINYINT  NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_post_user` (`post_id`, `user_id`)
) ENGINE = InnoDB COMMENT '帖子点赞表';

-- 帖子收藏表
CREATE TABLE IF NOT EXISTS `post_favour`
(
    `id`          BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `post_id`     BIGINT   NOT NULL COMMENT '帖子 id',
    `user_id`     BIGINT   NOT NULL COMMENT '用户 id',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `is_delete`   TINYINT  NOT NULL DEFAULT 0 COMMENT '逻辑删除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_post_user` (`post_id`, `user_id`),
    KEY `idx_user_id` (`user_id`)
) ENGINE = InnoDB COMMENT '帖子收藏表';

-- 搜索历史表（需求 R10，与 a5_search_history.sql 保持一致）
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

-- 初始管理员（密码为 BCrypt(12345678)，首次登录后请立即修改）
INSERT INTO `user` (`user_account`, `user_password`, `user_name`, `user_role`)
SELECT 'admin', '$2a$10$X5wFBtLrL/k49cmYtpf3ueFhXPKB0CJHzPJBfdqP8h5uYzXZhjGu6', '管理员', 'admin'
WHERE NOT EXISTS (SELECT 1 FROM `user` WHERE `user_account` = 'admin');
