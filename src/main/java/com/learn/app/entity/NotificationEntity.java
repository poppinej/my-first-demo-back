package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * 通知实体：一行就是"某账号因某次互动收到的一条通知"。
 *
 * <p>{@code postTitle} 是事件发生时的标题快照，不 join 帖子：目标删除或撤回草稿后仍要显示原标题（design 2.1）。
 *
 * <p>撤销即删行，因此 {@code deletedAt} 恒为 {@code null}；它仍由 {@link BaseEntity} 提供，只是为了与公共字段对齐。
 *
 * <p>{@code readAt} 是本表唯一的业务时间列，由 service 用注入的 {@code Clock} 写入；其余审计时间仍由数据库写。
 */
@Entity
@Table(name = "notifications")
public class NotificationEntity extends BaseEntity {

    @Column(name = "recipient_id", nullable = false)
    private long recipientId;

    @Column(name = "actor_id", nullable = false)
    private long actorId;

    @Convert(converter = NotificationTypeConverter.class)
    @Column(nullable = false, length = 32)
    private NotificationType type;

    @Column(name = "post_id", nullable = false)
    private long postId;

    @Column(name = "post_title", nullable = false, length = 200)
    private String postTitle;

    /** 仅 {@code comment_reply} 有值：被回复的新回复标识；其余类型为 {@code null}。 */
    @Column(name = "comment_id")
    private Long commentId;

    @Column(name = "read_at")
    private Instant readAt;

    /** JPA 需要的无参构造；store 侧也用它组装新通知。 */
    public NotificationEntity() {}

    public long getRecipientId() {
        return recipientId;
    }

    public void setRecipientId(long recipientId) {
        this.recipientId = recipientId;
    }

    public long getActorId() {
        return actorId;
    }

    public void setActorId(long actorId) {
        this.actorId = actorId;
    }

    public NotificationType getType() {
        return type;
    }

    public void setType(NotificationType type) {
        this.type = type;
    }

    public long getPostId() {
        return postId;
    }

    public void setPostId(long postId) {
        this.postId = postId;
    }

    public String getPostTitle() {
        return postTitle;
    }

    public void setPostTitle(String postTitle) {
        this.postTitle = postTitle;
    }

    public Long getCommentId() {
        return commentId;
    }

    public void setCommentId(Long commentId) {
        this.commentId = commentId;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public void setReadAt(Instant readAt) {
        this.readAt = readAt;
    }
}
