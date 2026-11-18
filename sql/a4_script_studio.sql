-- A4.1 AI 脚本工坊（Script Studio）领域模型
-- 依据《AI智能搜索需求与设计》第 9 章 §9.2；沿用 a3_*.sql 的 DDL 风格（InnoDB / utf8mb4_unicode_ci / 列注释）

-- 一次开发任务的异步状态（AI 开发新源 / 修复失效源）
CREATE TABLE IF NOT EXISTS script_dev_task (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_no       VARCHAR(64)  NOT NULL COMMENT '唯一对外任务号',
    owner_user_id BIGINT       NOT NULL COMMENT '发起用户',
    kind          VARCHAR(16)  NOT NULL COMMENT '任务类型：NEW/FIX',
    target_url    VARCHAR(1024) NULL COMMENT '目标站点地址',
    requirement   TEXT         NULL COMMENT '用户需求描述',
    visibility    VARCHAR(16)  NOT NULL DEFAULT 'PRIVATE' COMMENT '目标可见性：PRIVATE/PUBLIC',
    status        VARCHAR(16)  NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED/RUNNING/SUCCEEDED/FAILED/CANCELED',
    stage         VARCHAR(32)  NULL COMMENT '当前阶段（状态机节点）',
    round_no      INT          NOT NULL DEFAULT 0 COMMENT '当前轮次（上限 3）',
    error_message VARCHAR(1024) NULL COMMENT '失败原因',
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_task_no (task_no),
    KEY idx_owner (owner_user_id, create_time),
    KEY idx_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '脚本开发任务';

-- 每轮尝试一行（append-only，可审计）
CREATE TABLE IF NOT EXISTS script_revision (
    id               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id          BIGINT       NOT NULL COMMENT '所属任务',
    script_name      VARCHAR(64)  NOT NULL COMMENT '脚本名（全局唯一标识）',
    owner_user_id    BIGINT       NOT NULL COMMENT '归属用户',
    kind             VARCHAR(16)  NOT NULL COMMENT 'NEW/FIX',
    content          LONGTEXT     NOT NULL COMMENT '脚本全文',
    meta_json        TEXT         NULL COMMENT '解析出的元数据 JSON',
    round_no         INT          NOT NULL DEFAULT 1 COMMENT '轮次',
    static_status    VARCHAR(16)  NULL COMMENT '静态扫描结果：PASS/FAIL',
    static_json      TEXT         NULL COMMENT '静态扫描报告 JSON',
    ai_review_status VARCHAR(16)  NULL COMMENT 'AI 安全审核结果：SAFE/UNSAFE',
    ai_review_json   TEXT         NULL COMMENT 'AI 安全审核报告 JSON',
    test_status      VARCHAR(16)  NULL COMMENT '沙箱实测结果：PASS/FAIL',
    test_json        TEXT         NULL COMMENT '沙箱实测报告 JSON',
    quality_status   VARCHAR(16)  NULL COMMENT '质量校验结果：PASS/LOW',
    quality_json     TEXT         NULL COMMENT '质量校验报告 JSON',
    status           VARCHAR(24)  NOT NULL COMMENT 'DRAFT/STATIC_FAILED/AI_REJECTED/TEST_FAILED/QUALITY_FAILED/READY_TO_APPLY/PENDING_ADMIN/APPLIED/REJECTED/FAILED/SUPERSEDED',
    create_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_task_round (task_id, round_no),
    KEY idx_owner (owner_user_id, create_time),
    KEY idx_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '脚本修订版本（每轮一行）';

-- 生效脚本源（注册表事实源）：内置源 owner_user_id 为 NULL 且 visibility=PUBLIC
CREATE TABLE IF NOT EXISTS script_source (
    id                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    script_name        VARCHAR(64)  NOT NULL COMMENT '脚本名（全局唯一）',
    search_type        VARCHAR(32)  NOT NULL COMMENT '数据类型（SearchTypeEnum.value）',
    display_name       VARCHAR(128) NULL COMMENT '展示名',
    description        VARCHAR(512) NULL COMMENT '能力描述',
    source_url         VARCHAR(1024) NULL COMMENT '目标站点地址',
    owner_user_id      BIGINT       NULL COMMENT '归属用户（内置源为 NULL）',
    visibility         VARCHAR(16)  NOT NULL DEFAULT 'PRIVATE' COMMENT 'PRIVATE/PUBLIC',
    status             VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
    active_revision_id BIGINT       NULL COMMENT '当前生效的修订版本',
    content            LONGTEXT     NOT NULL COMMENT '脚本全文（注册表装载源）',
    checksum           VARCHAR(64)  NULL COMMENT 'SHA-256 checksum',
    requires_auth      TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否需要用户凭据',
    allowed_hosts      TEXT         NULL COMMENT '出网域名白名单 JSON 数组',
    filters            TEXT         NULL COMMENT '统一筛选声明 JSON',
    failure_count      INT          NOT NULL DEFAULT 0 COMMENT '连续失败计数',
    last_reload_time   DATETIME     NULL COMMENT '最近一次装载/重载时间',
    create_time        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_script_name (script_name),
    KEY idx_visibility_status (visibility, status),
    KEY idx_owner (owner_user_id),
    KEY idx_search_type (search_type)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '生效脚本源（注册表事实源）';

-- 全链路审计（每步一行）
CREATE TABLE IF NOT EXISTS script_revision_event (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    revision_id BIGINT       NOT NULL COMMENT '所属修订版本',
    round_no    INT          NULL COMMENT '轮次',
    event_type  VARCHAR(32)  NOT NULL COMMENT 'GENERATE/STATIC/AI_REVIEW/TEST/QUALITY/REVISE/APPLY/REQUEST_PUBLIC/ADMIN_APPROVE/ADMIN_REJECT/DISABLE/ENABLE',
    actor       VARCHAR(64)  NULL COMMENT '操作者：SYSTEM/ADMIN:{id}/OWNER:{id}',
    status      VARCHAR(16)  NULL COMMENT '该步结果',
    summary     VARCHAR(512) NULL COMMENT '摘要',
    detail_json TEXT         NULL COMMENT '明细报告 JSON',
    model       VARCHAR(64)  NULL COMMENT '使用的模型',
    tokens      INT          NULL COMMENT 'token 消耗',
    duration_ms BIGINT       NULL COMMENT '耗时（毫秒）',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_revision (revision_id, round_no),
    KEY idx_event_type (event_type)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '脚本修订审计事件';

-- 每用户凭据（如 pixiv Cookie）：AES-GCM 加密存储，永不进模型上下文
CREATE TABLE IF NOT EXISTS user_source_credential (
    id                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id           BIGINT       NOT NULL COMMENT '所属用户',
    host              VARCHAR(128) NOT NULL COMMENT '目标主机（按 host 匹配注入）',
    script_name       VARCHAR(64)  NULL COMMENT '关联脚本名（可空）',
    credential_cipher TEXT         NOT NULL COMMENT 'AES-GCM 密文',
    create_time       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_host (user_id, host)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT '用户数据源凭据（加密）';
