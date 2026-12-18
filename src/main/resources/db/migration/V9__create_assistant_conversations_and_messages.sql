-- AI 助手会话与消息：会话按登录用户隔离，消息归属单个会话。
-- 遵循 database-convention：雪花 BIGINT 主键、无物理外键、非空引用列带索引、
-- 枚举 VARCHAR + CHECK、软删除 deleted_at、长文本 TEXT 无默认值无索引、时间列由数据库默认值与 ON UPDATE 写入。

CREATE TABLE assistant_conversations
(
    id              BIGINT      NOT NULL COMMENT '雪花主键，应用生成',
    user_id         BIGINT      NOT NULL COMMENT '归属用户 users.id，无物理外键',
    last_message_at DATETIME(3) NOT NULL COMMENT '最近一条消息写入时刻，由 service 用注入的 Clock 写入',
    created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at      DATETIME(3) NULL COMMENT '软删除时间，业务读取过滤 deleted_at IS NULL',
    version         INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    -- 服务查询：按用户取最近活跃未删除会话
    -- WHERE user_id = ? AND deleted_at IS NULL ORDER BY last_message_at DESC, id DESC LIMIT 1
    KEY idx_assistant_conversations_user_latest (user_id, last_message_at, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT 'AI 助手会话';

CREATE TABLE assistant_messages
(
    id              BIGINT      NOT NULL COMMENT '雪花主键，应用生成',
    conversation_id BIGINT      NOT NULL COMMENT '所属会话 assistant_conversations.id，无物理外键',
    role            VARCHAR(16) NOT NULL COMMENT 'user / assistant',
    content         TEXT        NOT NULL COMMENT '消息正文：用户输入 1-500 字；助手回复长度由模型决定',
    created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at      DATETIME(3) NULL COMMENT '软删除时间，业务读取过滤 deleted_at IS NULL',
    version         INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    -- 服务查询：按会话取最近 N 条（窗口裁剪）与最近 50 条（最近会话恢复），倒序查后反转
    -- WHERE conversation_id = ? AND deleted_at IS NULL ORDER BY created_at DESC, id DESC LIMIT ?
    KEY idx_assistant_messages_conversation_created (conversation_id, created_at, id),
    CONSTRAINT ck_assistant_messages_role CHECK (role IN ('user', 'assistant'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT 'AI 助手消息';
