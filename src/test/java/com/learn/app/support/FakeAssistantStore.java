package com.learn.app.support;

import com.learn.app.entity.AssistantConversationEntity;
import com.learn.app.entity.AssistantMessageEntity;
import com.learn.app.repository.AssistantStore;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 测试用的进程内 {@link AssistantStore}：只服务 service 层单测，不参与生产装配。
 *
 * <p>刻意复刻真库的关键性质：所有读取过滤 {@code deleted_at}；归属查询按 {@code (id, userId)} 且他人与不存在同形为空； {@link
 * #findRecentMessages} 先按 {@code (createdAt DESC, id DESC)} 倒序取 {@code limit} 条再反转为时间正序； {@link
 * #saveAssistantReply} 同时插入助手消息并更新会话 {@code lastMessageAt}。
 */
public class FakeAssistantStore implements AssistantStore {

    private final Map<Long, AssistantConversationEntity> conversations = new LinkedHashMap<>();
    private final Map<Long, AssistantMessageEntity> messages = new LinkedHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(1000L);
    private final Clock clock;

    public FakeAssistantStore(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void insertConversation(AssistantConversationEntity conversation) {
        Instant now = clock.instant();
        conversation.setId(idSequence.incrementAndGet());
        conversation.setCreatedAt(now);
        conversation.setUpdatedAt(now);
        conversation.setDeletedAt(null);
        conversation.setVersion(0);
        conversations.put(conversation.getId(), conversation);
    }

    @Override
    public Optional<AssistantConversationEntity> findOwnedConversation(long id, long userId) {
        return Optional.ofNullable(conversations.get(id))
                .filter(conversation -> conversation.getDeletedAt() == null)
                .filter(conversation -> isOwned(conversation, userId));
    }

    @Override
    public Optional<AssistantConversationEntity> findLatestConversation(long userId) {
        return conversations.values().stream()
                .filter(conversation -> conversation.getDeletedAt() == null)
                .filter(conversation -> isOwned(conversation, userId))
                .max(
                        Comparator.comparing(AssistantConversationEntity::getLastMessageAt)
                                .thenComparing(AssistantConversationEntity::getId));
    }

    @Override
    public void touchConversation(long id, long userId, Instant lastMessageAt) {
        conversations.values().stream()
                .filter(conversation -> conversation.getId() == id)
                .filter(conversation -> conversation.getDeletedAt() == null)
                .filter(conversation -> isOwned(conversation, userId))
                .forEach(
                        conversation -> {
                            conversation.setLastMessageAt(lastMessageAt);
                            conversation.setUpdatedAt(clock.instant());
                        });
    }

    @Override
    public void insertMessage(AssistantMessageEntity message) {
        Instant now = clock.instant();
        message.setId(idSequence.incrementAndGet());
        message.setCreatedAt(now);
        message.setUpdatedAt(now);
        message.setDeletedAt(null);
        message.setVersion(0);
        messages.put(message.getId(), message);
    }

    @Override
    public List<AssistantMessageEntity> findRecentMessages(long conversationId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        List<AssistantMessageEntity> visible = new ArrayList<>();
        for (AssistantMessageEntity message : messages.values()) {
            if (message.getDeletedAt() == null
                    && message.getConversationId() != null
                    && message.getConversationId() == conversationId) {
                visible.add(message);
            }
        }
        visible.sort(
                Comparator.comparing(AssistantMessageEntity::getCreatedAt)
                        .thenComparing(AssistantMessageEntity::getId)
                        .reversed());
        List<AssistantMessageEntity> window =
                visible.size() > limit
                        ? new ArrayList<>(visible.subList(0, limit))
                        : new ArrayList<>(visible);
        Collections.reverse(window);
        return List.copyOf(window);
    }

    @Override
    public void saveAssistantReply(
            long conversationId, long userId, AssistantMessageEntity reply, Instant now) {
        insertMessage(reply);
        touchConversation(conversationId, userId, now);
    }

    /** 全部会话（含已软删）：用于断言「不写库」与「不新增会话」。 */
    public List<AssistantConversationEntity> conversations() {
        return new ArrayList<>(conversations.values());
    }

    /** 全部消息（含已软删），按插入顺序：用于断言落库内容与条数。 */
    public List<AssistantMessageEntity> messages() {
        return new ArrayList<>(messages.values());
    }

    public int conversationCount() {
        return conversations.size();
    }

    public int messageCount() {
        return messages.size();
    }

    /** 模拟软删除会话：让 service 查询时的 {@code deleted_at IS NULL} 过滤可被验证。 */
    public void softDeleteConversation(long id) {
        AssistantConversationEntity conversation = conversations.get(id);
        if (conversation != null) {
            conversation.setDeletedAt(clock.instant());
        }
    }

    /** 模拟软删除消息。 */
    public void softDeleteMessage(long id) {
        AssistantMessageEntity message = messages.get(id);
        if (message != null) {
            message.setDeletedAt(clock.instant());
        }
    }

    private static boolean isOwned(AssistantConversationEntity conversation, long userId) {
        return conversation.getUserId() != null && conversation.getUserId() == userId;
    }
}
