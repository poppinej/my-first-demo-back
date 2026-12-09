package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * 收藏实体：帖子与账号之间的可撤销关系。
 *
 * <p>取消即删行（design D1），因此 {@code deletedAt} 恒为 {@code null}；保留公共列只为与 {@link BaseEntity} 对齐， 查询仍按约定过滤
 * {@code deleted_at IS NULL}。
 */
@Entity
@Table(name = "post_collects")
public class PostCollectEntity extends BaseEntity {

    @Column(name = "post_id", nullable = false)
    private long postId;

    @Column(name = "user_id", nullable = false)
    private long userId;

    public PostCollectEntity() {}

    public long getPostId() {
        return postId;
    }

    public void setPostId(long postId) {
        this.postId = postId;
    }

    public long getUserId() {
        return userId;
    }

    public void setUserId(long userId) {
        this.userId = userId;
    }
}
