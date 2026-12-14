-- 通知表：四类事件为接收人留下的可读条目。
-- 属于「可撤销关系表」门类：取消点赞 / 取消收藏时物理删行，deleted_at 恒为 NULL；
-- 帖子标题存快照列，目标删除或撤回草稿后条目仍能显示事件发生时的标题。
-- 不建物理外键，引用列只留索引；type 存可读值，允许集合由 CHECK 表达。

CREATE TABLE notifications
(
    id          BIGINT       NOT NULL COMMENT '雪花主键，应用生成',
    recipient_id BIGINT      NOT NULL COMMENT '接收人 users.id，无物理外键',
    actor_id    BIGINT       NOT NULL COMMENT '操作者 users.id，无物理外键',
    type        VARCHAR(32)  NOT NULL COMMENT 'post_vote / post_comment / comment_reply / post_collect',
    post_id     BIGINT       NOT NULL COMMENT '目标帖子 posts.id，无物理外键',
    post_title  VARCHAR(200) NOT NULL COMMENT '事件发生时的标题快照，与 posts.title 长度一致',
    comment_id  BIGINT       NULL COMMENT '仅 comment_reply 有值：被回复的新回复标识 post_comments.id',
    read_at     DATETIME(3)  NULL COMMENT 'NULL 即未读；由 service 用注入的 Clock 写入',
    created_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    deleted_at  DATETIME(3)  NULL COMMENT '恒为 NULL：撤销即删行，保留此列只为与公共字段对齐',
    version     INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本，由 JPA 维护',
    PRIMARY KEY (id),
    KEY idx_notifications_recipient_created (recipient_id, created_at),
    KEY idx_notifications_recipient_unread (recipient_id, read_at),
    KEY idx_notifications_source (post_id, actor_id, type),
    CONSTRAINT ck_notifications_type CHECK (type IN ('post_vote', 'post_comment', 'comment_reply', 'post_collect'))
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT '通知，四类事件，撤销即删行';
