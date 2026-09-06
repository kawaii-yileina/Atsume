-- A2.4 订阅更新流：关键词 + 数据源的自动盯梢（红点 + 3 小时轮询 diff）
-- 说明：硬删除（无逻辑删除），唯一索引复用允许重复订阅

CREATE TABLE IF NOT EXISTS subscription (
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id         BIGINT       NOT NULL COMMENT '订阅人',
    search_type     VARCHAR(32)  NOT NULL COMMENT '数据源类型（album/illustration/picture/web）',
    keyword         VARCHAR(64)  NOT NULL COMMENT '订阅关键词（已脱敏）',
    new_count       INT          NOT NULL DEFAULT 0 COMMENT '未读新增条数（红点）',
    last_seen_keys  MEDIUMTEXT   NULL COMMENT '最近一页条目键快照（JSON 数组，diff 基准）',
    last_sync_time  DATETIME     NULL COMMENT '最近检查时间',
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_type_keyword (user_id, search_type, keyword),
    KEY idx_user_unread (user_id, new_count)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '订阅更新流';
