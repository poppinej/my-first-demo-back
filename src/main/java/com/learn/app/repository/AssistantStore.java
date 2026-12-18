package com.learn.app.repository;

import com.learn.app.entity.AssistantConversationEntity;
import com.learn.app.entity.AssistantMessageEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * AI 助手会话与消息的数据访问口径。
 *
 * <p>所有读取都过滤 {@code deleted_at IS NULL}；归属校验在 store 层完成，他人会话与不存在同形（{@code empty}）。
 *
 * <p>标识与审计时间由实现写入；{@code last_message_at} 是业务时间，由调用方传入。
 */
public interface AssistantStore {

    /** 写入一条会话；标识与审计时间由实现生成。 */
    void insertConversation(AssistantConversationEntity conversation);

    /** 按会话标识取本人未删除会话；他人会话与不存在同形（{@code empty}）。 */
    Optional<AssistantConversationEntity> findOwnedConversation(long id, long userId);

    /** 按用户取最近活跃的未删除会话：{@code last_message_at DESC, id DESC}。 */
    Optional<AssistantConversationEntity> findLatestConversation(long userId);

    /** 更新本人未删除会话的最近活跃时刻；直接 UPDATE，不触发实体乐观锁。 */
    void touchConversation(long id, long userId, Instant lastMessageAt);

    /** 写入一条消息；标识与审计时间由实现生成。 */
    void insertMessage(AssistantMessageEntity message);

    /** 取会话最近 {@code limit} 条未删除消息，倒序裁剪后按时间正序返回。 */
    List<AssistantMessageEntity> findRecentMessages(long conversationId, int limit);

    /** 在同一事务内插入助手消息并更新会话最近活跃时刻。 */
    void saveAssistantReply(
            long conversationId, long userId, AssistantMessageEntity reply, Instant now);
}
