-- 帖子互动三表。引用列按 database-convention 不建物理外键，只保留列与索引。
-- 删除策略分两类：评论软删除（子回复需要父评论锚点，且要能呈现"已删除占位"）；
-- 投票与收藏取消即物理删行，让 UNIQUE (post_id, user_id) 天然成立（NULL 让唯一索引失效，故不能把 deleted_at 放进唯一键）。

CREATE TABLE post_comments
(
    id                BIGINT      NOT NULL COMMENT '雪花主键，应用生成',
    post_id           BIGINT      NOT NULL COMMENT '所在帖子 posts.id，无物理外键',
    author_id         BIGINT      NOT NULL COMMENT '评论作者 users.id，无物理外键',
    parent_comment_id BIGINT      NULL COMMENT '父评论 post_comments.id；空为顶层评论，只允许指向顶层评论',
    content           TEXT        NOT NULL COMMENT '正文，1 到 2000 字符',
    created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at        DATETIME(3) NULL COMMENT '软删除标记，业务读取需过滤',
    version           INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    KEY idx_post_comments_thread (post_id, parent_comment_id, deleted_at, created_at),
    KEY idx_post_comments_parent (parent_comment_id),
    KEY idx_post_comments_author_id (author_id),
    CONSTRAINT ck_post_comments_content_len CHECK (CHAR_LENGTH(content) BETWEEN 1 AND 2000)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '帖子评论，两层结构，软删除';

CREATE TABLE post_votes
(
    id         BIGINT      NOT NULL COMMENT '雪花主键，应用生成',
    post_id    BIGINT      NOT NULL COMMENT '被投票的帖子 posts.id，无物理外键',
    user_id    BIGINT      NOT NULL COMMENT '投票者 users.id，无物理外键',
    vote_type  VARCHAR(8)  NOT NULL COMMENT 'up 或 down，存可读值不存数字',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at DATETIME(3) NULL COMMENT '恒为 NULL：取消投票即删行，保留此列只为与公共字段对齐',
    version    INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    UNIQUE KEY uq_post_votes_post_user (post_id, user_id),
    KEY idx_post_votes_user_id (user_id),
    CONSTRAINT ck_post_votes_type CHECK (vote_type IN ('up', 'down'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '帖子投票，一人一票，取消即删行';

CREATE TABLE post_collects
(
    id         BIGINT      NOT NULL COMMENT '雪花主键，应用生成',
    post_id    BIGINT      NOT NULL COMMENT '被收藏的帖子 posts.id，无物理外键',
    user_id    BIGINT      NOT NULL COMMENT '收藏者 users.id，无物理外键',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at DATETIME(3) NULL COMMENT '恒为 NULL：取消收藏即删行，保留此列只为与公共字段对齐',
    version    INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    UNIQUE KEY uq_post_collects_post_user (post_id, user_id),
    KEY idx_post_collects_user (user_id, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '帖子收藏，一人一收，取消即删行';
