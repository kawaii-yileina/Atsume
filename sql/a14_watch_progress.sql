-- A14 跨作品观看进度（番剧/连续剧/小说/漫画）
USE nexus_search;

CREATE TABLE IF NOT EXISTS `watch_progress`
(
    `id`               BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`          BIGINT       NOT NULL,
    `content_type`     VARCHAR(16)  NOT NULL COMMENT 'novel/comic/anime/drama',
    `content_key`      VARCHAR(512) NOT NULL COMMENT '作品标识，取详情地址',
    `title`            VARCHAR(255) NOT NULL,
    `cover_url`        VARCHAR(1024) DEFAULT NULL,
    `detail_url`       VARCHAR(1024) DEFAULT NULL,
    `source_name`      VARCHAR(64)   DEFAULT NULL,
    `unit_index`       INT           DEFAULT NULL COMMENT '集/章序号',
    `unit_title`       VARCHAR(255)  DEFAULT NULL,
    `unit_url`         VARCHAR(1024) DEFAULT NULL,
    `position_seconds` INT          NOT NULL DEFAULT 0 COMMENT '视频播放秒数；章节类固定 0',
    `duration_seconds` INT          NOT NULL DEFAULT 0,
    `create_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_content` (`user_id`, `content_type`, `content_key`(255)),
    KEY `idx_user_update` (`user_id`, `update_time`)
) ENGINE = InnoDB COMMENT 'episodic work watch progress';
