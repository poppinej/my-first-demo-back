package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * 评论实体：两层结构，回复只指向同帖子的顶层评论（design D5）。
 *
 * <p>与投票、收藏不同，评论取消后不删行：子回复需要父评论锚点，且列表要能呈现「已删除占位」（design D8）。 {@code parentCommentId}
 * 为空表示顶层评论；非空时指向一条顶层评论的标识。
 */
@Entity
@Table(name = "post_comments")
public class PostCommentEntity extends BaseEntity {

    @Column(name = "post_id", nullable = false)
    private long postId;

    @Column(name = "author_id", nullable = false)
    private long authorId;

    @Column(name = "parent_comment_id")
    private Long parentCommentId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    public PostCommentEntity() {}

    public long getPostId() {
        return postId;
    }

    public void setPostId(long postId) {
        this.postId = postId;
    }

    public long getAuthorId() {
        return authorId;
    }

    public void setAuthorId(long authorId) {
        this.authorId = authorId;
    }

    public Long getParentCommentId() {
        return parentCommentId;
    }

    public void setParentCommentId(Long parentCommentId) {
        this.parentCommentId = parentCommentId;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
