package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * AI 助手会话实体：归属单个用户，记录最近一条消息写入时刻。
 *
 * <p>{@code lastMessageAt} 是业务时间，由 service 用注入的 {@code Clock} 计算后传入；其余审计时间由数据库写入。
 */
@Entity
@Table(name = "assistant_conversations")
public class AssistantConversationEntity extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "last_message_at", nullable = false)
    private Instant lastMessageAt;

    /** JPA 需要的无参构造；store 与 service 侧也用它组装新会话。 */
    public AssistantConversationEntity() {}

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Instant getLastMessageAt() {
        return lastMessageAt;
    }

    public void setLastMessageAt(Instant lastMessageAt) {
        this.lastMessageAt = lastMessageAt;
    }
}
