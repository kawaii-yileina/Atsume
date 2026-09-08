-- A3.1 口味画像：显式行为沉淀（搜索关键词 + 收藏标签 + 订阅关键词）
-- 隐私红线：画像必须显式可查看/可清除（个人中心"我的画像"），不使用对话正文文本

CREATE TABLE IF NOT EXISTS taste_profile (
    id            BIGINT     NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id       BIGINT     NOT NULL COMMENT '用户',
    tags_json     MEDIUMTEXT NULL COMMENT '偏好标签 [{"tag":"...","weight":3}]',
    keywords_json MEDIUMTEXT NULL COMMENT '偏好关键词 [{"keyword":"...","weight":3}]',
    create_time   DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time   DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '口味画像';
