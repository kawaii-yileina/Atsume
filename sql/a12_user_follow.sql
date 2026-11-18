-- A12 user follow relations
USE nexus_search;

DROP TABLE IF EXISTS `user_friend`;

CREATE TABLE IF NOT EXISTS `user_follow`
(
    `id`           BIGINT   NOT NULL AUTO_INCREMENT COMMENT 'primary key',
    `follower_id`  BIGINT   NOT NULL COMMENT 'user who follows',
    `following_id` BIGINT   NOT NULL COMMENT 'user being followed',
    `create_time`  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_follow_pair` (`follower_id`, `following_id`),
    KEY `idx_following` (`following_id`, `create_time`)
) ENGINE = InnoDB COMMENT 'user follow relations';
