-- A4.1 LLM 配置：按角色可配 provider(base-url)/model/apiKey，管理员运行时可改（默认取配置文件）
CREATE TABLE IF NOT EXISTS llm_config (
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    role            VARCHAR(32)  NOT NULL COMMENT 'LLM 角色：doctor/reviewer/quality',
    base_url        VARCHAR(512) NOT NULL COMMENT 'OpenAI 兼容 base-url（提供商）',
    api_key_cipher  TEXT         NULL COMMENT 'API Key 密文（AES-GCM）',
    model           VARCHAR(128) NOT NULL COMMENT '模型名',
    temperature     DECIMAL(3,2) NOT NULL DEFAULT 0.20 COMMENT '温度',
    max_tokens      INT          NOT NULL DEFAULT 4096 COMMENT '最大输出 token',
    timeout_seconds INT          NOT NULL DEFAULT 120 COMMENT '超时（秒）',
    enabled         TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用',
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_role (role)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT 'LLM 角色配置（数据库覆盖，缺省取配置文件）';
