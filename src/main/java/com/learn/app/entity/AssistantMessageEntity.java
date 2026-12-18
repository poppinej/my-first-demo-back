package com.learn.app.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * AI 助手消息实体：一行是某个会话里的一条用户输入或助手回复。
 *
 * <p>{@code role} 以可读值 {@code user} / {@code assistant} 存库；{@code content} 为 {@code TEXT}，不设默认值与索引。
 */
@Entity
@Table(name = "assistant_messages")
public class AssistantMessageEntity extends BaseEntity {

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;

    @Convert(converter = AssistantMessageRoleConverter.class)
    @Column(nullable = false, length = 16)
    private AssistantMessageRole role;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    /** JPA 需要的无参构造；store 与 service 侧也用它组装新消息。 */
    public AssistantMessageEntity() {}

    public Long getConversationId() {
        return conversationId;
    }

    public void setConversationId(Long conversationId) {
        this.conversationId = conversationId;
    }

    public AssistantMessageRole getRole() {
        return role;
    }

    public void setRole(AssistantMessageRole role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
