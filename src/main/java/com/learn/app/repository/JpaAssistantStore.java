package com.learn.app.repository;

import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.entity.AssistantConversationEntity;
import com.learn.app.entity.AssistantMessageEntity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 助手会话与消息的 MySQL 实现：标识与审计时间的写入口只在这里。
 *
 * <p>{@code id} 由 {@link SnowflakeIdGenerator} 生成（不用 {@code AUTO_INCREMENT}），{@code createdAt} /
 * {@code updatedAt} 由数据库默认值与 {@code ON UPDATE} 写入，实体侧只回读；{@code lastMessageAt} 是业务时间，由调用方传入。
 */
@Repository
public class JpaAssistantStore implements AssistantStore {

    private final AssistantConversationJpaRepository conversations;
    private final AssistantMessageJpaRepository messages;
    private final SnowflakeIdGenerator idGenerator;

    public JpaAssistantStore(
            AssistantConversationJpaRepository conversations,
            AssistantMessageJpaRepository messages,
            SnowflakeIdGenerator idGenerator) {
        this.conversations = conversations;
        this.messages = messages;
        this.idGenerator = idGenerator;
    }

    @Override
    @Transactional
    public void insertConversation(AssistantConversationEntity conversation) {
        conversation.setId(idGenerator.nextId());
        conversation.setDeletedAt(null);
        conversation.setVersion(0);
        AssistantConversationEntity saved = conversations.saveAndFlush(conversation);
        // 主键已赋值让 Spring Data 走 merge：数据库生成的列只回读到托管副本，必须回填。
        conversation.setCreatedAt(saved.getCreatedAt());
        conversation.setUpdatedAt(saved.getUpdatedAt());
        conversation.setVersion(saved.getVersion());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AssistantConversationEntity> findOwnedConversation(long id, long userId) {
        return conversations.findOwned(id, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AssistantConversationEntity> findLatestConversation(long userId) {
        return conversations.findLatest(userId, PageRequest.of(0, 1)).stream().findFirst();
    }

    @Override
    @Transactional
    public void touchConversation(long id, long userId, Instant lastMessageAt) {
        conversations.touch(id, userId, lastMessageAt);
    }

    @Override
    @Transactional
    public void insertMessage(AssistantMessageEntity message) {
        message.setId(idGenerator.nextId());
        message.setDeletedAt(null);
        message.setVersion(0);
        AssistantMessageEntity saved = messages.saveAndFlush(message);
        // 主键已赋值让 Spring Data 走 merge：数据库生成的列只回读到托管副本，必须回填。
        message.setCreatedAt(saved.getCreatedAt());
        message.setUpdatedAt(saved.getUpdatedAt());
        message.setVersion(saved.getVersion());
    }

    @Override
    @Transactional(readOnly = true)
    public List<AssistantMessageEntity> findRecentMessages(long conversationId, int limit) {
        List<AssistantMessageEntity> recent =
                new ArrayList<>(messages.findRecent(conversationId, PageRequest.of(0, limit)));
        Collections.reverse(recent);
        return List.copyOf(recent);
    }

    @Override
    @Transactional
    public void saveAssistantReply(
            long conversationId, long userId, AssistantMessageEntity reply, Instant now) {
        insertMessage(reply);
        touchConversation(conversationId, userId, now);
    }
}
