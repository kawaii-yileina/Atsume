-- A3.3 发掘池：跨会话的候选内容池（按用户 + 来源关键词去重 + 喜欢/不喜欢反馈闭环）

CREATE TABLE IF NOT EXISTS discovery_item (
    id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id        BIGINT       NOT NULL COMMENT '所属用户',
    search_type    VARCHAR(32)  NOT NULL COMMENT '内容类型（album/illustration）',
    content_key    VARCHAR(512) NOT NULL COMMENT '内容唯一键（与收藏 content-key 对齐）',
    title          VARCHAR(256) NULL COMMENT '标题',
    cover_url      VARCHAR(512) NULL COMMENT '封面',
    detail_url     VARCHAR(512) NULL COMMENT '详情地址',
    source         VARCHAR(64)  NULL COMMENT '来源展示名',
    tags_json      MEDIUMTEXT   NULL COMMENT '条目标签 JSON 数组',
    source_keyword VARCHAR(64)  NULL COMMENT '发掘来源关键词（反馈回写画像用）',
    status         VARCHAR(16)  NOT NULL DEFAULT 'pending' COMMENT 'pending/liked/disliked',
    create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_discovery (user_id, source_keyword, content_key(180)),
    KEY idx_user_status (user_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '发掘池';
