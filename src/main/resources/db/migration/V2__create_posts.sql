-- 帖子表。author_id 指向 users.id，按 database-convention 不建物理外键，只保留列与非空索引。
CREATE TABLE posts
(
    id           BIGINT        NOT NULL COMMENT '雪花主键，应用生成',
    author_id    BIGINT        NOT NULL COMMENT '作者 users.id，无物理外键',
    title        VARCHAR(200)  NOT NULL COMMENT '标题，与 PostCreateRequest 上限一致',
    content      LONGTEXT      NOT NULL COMMENT '正文，上限 50000 字符',
    cover_image  VARCHAR(2048) NULL COMMENT '封面绝对地址，可空',
    tags         JSON          NOT NULL COMMENT '小写 kebab-case 标签数组，最多 8 个',
    status       VARCHAR(16)   NOT NULL COMMENT 'draft / published',
    published_at DATETIME(3)   NULL COMMENT '发布时刻，草稿为 null',
    created_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at   DATETIME(3)   NULL COMMENT '软删除标记，业务读取需过滤',
    version      INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    KEY idx_posts_author_id (author_id),
    KEY idx_posts_list (status, deleted_at, published_at),
    CONSTRAINT ck_posts_status CHECK (status IN ('draft', 'published')),
    CONSTRAINT ck_posts_tags_is_array CHECK (JSON_TYPE(tags) = 'ARRAY')
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '帖子';
