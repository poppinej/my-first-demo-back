-- 账号表。公共五列的语义见 openspec/specs/database-convention/spec.md：主键由应用生成（雪花）、
-- created_at / updated_at 由数据库写入、软删除用 deleted_at、version 供乐观锁使用。
CREATE TABLE users
(
    id                  BIGINT       NOT NULL COMMENT '雪花主键，应用生成',
    email               VARCHAR(255) NOT NULL COMMENT '登录邮箱，业务唯一',
    password_hash       VARCHAR(255) NOT NULL COMMENT '口令散列，不存明文',
    nickname            VARCHAR(64)  NULL COMMENT '展示名，注册时可为空',
    status              VARCHAR(32)  NOT NULL COMMENT 'active / email_unverified / locked / deleted',
    password_changed_at DATETIME(3)  NULL COMMENT '口令最后变更时间，null 表示从未改过',
    created_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at          DATETIME(3)  NULL COMMENT '软删除标记，业务读取需过滤',
    version             INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    UNIQUE KEY uq_users_email (email),
    CONSTRAINT ck_users_status CHECK (status IN ('active', 'email_unverified', 'locked', 'deleted'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '账号';
