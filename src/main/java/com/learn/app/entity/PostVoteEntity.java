package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * 帖子投票实体：一行就是一条"某账号对某帖子的当前票"。
 *
 * <p>取消投票即删行，因此 {@code deletedAt} 恒为 {@code null}；它仍由 {@link BaseEntity} 提供，只是为了与公共字段对齐。
 *
 * <p>唯一键 {@code uq_post_votes_post_user} 在迁移脚本里，不在注解里：{@code ddl-auto=validate} 下注解不产生
 * DDL，也校验不到唯一约束。
 */
@Entity
@Table(name = "post_votes")
public class PostVoteEntity extends BaseEntity {

    @Column(name = "post_id", nullable = false)
    private long postId;

    @Column(name = "user_id", nullable = false)
    private long userId;

    @Convert(converter = VoteTypeConverter.class)
    @Column(name = "vote_type", nullable = false, length = 8)
    private VoteType voteType;

    /** JPA 需要的无参构造；store 侧也用它组装新投票。 */
    public PostVoteEntity() {}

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

    public VoteType getVoteType() {
        return voteType;
    }

    public void setVoteType(VoteType voteType) {
        this.voteType = voteType;
    }
}
