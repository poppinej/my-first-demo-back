package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.entity.AssistantConversationEntity;
import com.learn.app.entity.AssistantMessageEntity;
import com.learn.app.entity.AssistantMessageRole;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验收 {@code assistant_conversations} / {@code assistant_messages} 的 SQL 口径：雪花标识与时间回填、最近会话排序、
 * 窗口裁剪后的正序返回、软删除过滤、归属隔离与助手回复的组合事务。
 */
@SpringBootTest
class JpaAssistantStoreTest {

    private static final long USER = 9_101L;
    private static final long OTHER_USER = 9_102L;

    @Autowired private AssistantStore assistantStore;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void cleanAssistantTables() {
        jdbc.update("DELETE FROM assistant_messages");
        jdbc.update("DELETE FROM assistant_conversations");
    }

    @Test
    @DisplayName("插入会话：回填雪花 id、数据库写入审计时间，version 为 0")
    void insertConversationBackfillsIdAndTimes() {
        Instant lastMessageAt = Instant.parse("2026-03-01T10:00:00.000Z");
        AssistantConversationEntity saved = recordConversation(USER, lastMessageAt);

        assertThat(saved.getId()).isNotNull().isPositive();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getDeletedAt()).isNull();
        assertThat(saved.getVersion()).isZero();
        assertThat(saved.getLastMessageAt()).isEqualTo(lastMessageAt);

        Long rows =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM assistant_conversations WHERE id = ? AND user_id = ?",
                        Long.class,
                        saved.getId(),
                        USER);
        assertThat(rows).isEqualTo(1L);
    }

    @Test
    @DisplayName("插入消息：回填雪花 id 与时间，角色按可读值落库并可还原")
    void insertMessageBackfillsIdAndStoresRoleAsReadableValue() {
        AssistantConversationEntity conversation =
                recordConversation(USER, Instant.parse("2026-03-01T10:00:00.000Z"));

        AssistantMessageEntity saved =
                recordMessage(conversation.getId(), AssistantMessageRole.USER, "你好");
        AssistantMessageEntity reply =
                recordMessage(conversation.getId(), AssistantMessageRole.ASSISTANT, "你好，请问想去哪里？");

        assertThat(saved.getId()).isNotNull().isPositive();
        assertThat(reply.getId()).isNotNull().isPositive().isNotEqualTo(saved.getId());
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getDeletedAt()).isNull();
        assertThat(saved.getVersion()).isZero();

        String storedRole =
                jdbc.queryForObject(
                        "SELECT role FROM assistant_messages WHERE id = ?",
                        String.class,
                        saved.getId());
        assertThat(storedRole).isEqualTo("user");
        String storedReplyRole =
                jdbc.queryForObject(
                        "SELECT role FROM assistant_messages WHERE id = ?",
                        String.class,
                        reply.getId());
        assertThat(storedReplyRole).isEqualTo("assistant");

        List<AssistantMessageEntity> loaded =
                assistantStore.findRecentMessages(conversation.getId(), 10);
        assertThat(loaded)
                .extracting(AssistantMessageEntity::getRole)
                .containsExactly(AssistantMessageRole.USER, AssistantMessageRole.ASSISTANT);
        assertThat(loaded)
                .extracting(AssistantMessageEntity::getContent)
                .containsExactly("你好", "你好，请问想去哪里？");
    }

    @Test
    @DisplayName("最近会话按 last_message_at 倒序，同刻按 id 倒序，排除他人与已删除会话")
    void findLatestConversationOrdersByLastMessageAtThenIdDesc() {
        long older = recordConversation(USER, Instant.parse("2026-03-01T10:00:00.000Z")).getId();
        long newer = recordConversation(USER, Instant.parse("2026-03-01T12:00:00.000Z")).getId();
        long deleted = recordConversation(USER, Instant.parse("2026-03-01T13:00:00.000Z")).getId();
        long otherUsers =
                recordConversation(OTHER_USER, Instant.parse("2026-03-01T14:00:00.000Z")).getId();
        softDeleteConversation(deleted);

        assertThat(assistantStore.findLatestConversation(USER))
                .get()
                .extracting(AssistantConversationEntity::getId)
                .isEqualTo(newer);
        assertThat(older).isNotEqualTo(newer);

        Instant tieAt = Instant.parse("2026-03-01T15:00:00.000Z");
        long tieFirst = recordConversation(USER, tieAt).getId();
        assertThat(assistantStore.findLatestConversation(USER))
                .get()
                .extracting(AssistantConversationEntity::getId)
                .isEqualTo(tieFirst);
        long tieSecond = recordConversation(USER, tieAt).getId();
        assertThat(tieSecond).isGreaterThan(tieFirst);
        assertThat(assistantStore.findLatestConversation(USER))
                .get()
                .extracting(AssistantConversationEntity::getId)
                .isEqualTo(tieSecond);

        assertThat(assistantStore.findLatestConversation(OTHER_USER))
                .get()
                .extracting(AssistantConversationEntity::getId)
                .isEqualTo(otherUsers);
    }

    @Test
    @DisplayName("没有会话或只有已删除会话时最近会话为空")
    void findLatestConversationIsEmptyWithoutVisibleConversation() {
        recordConversation(OTHER_USER, Instant.parse("2026-03-01T10:00:00.000Z"));
        long deleted = recordConversation(USER, Instant.parse("2026-03-01T11:00:00.000Z")).getId();
        softDeleteConversation(deleted);

        assertThat(assistantStore.findLatestConversation(USER)).isEmpty();
    }

    @Test
    @DisplayName("最近消息倒序 LIMIT 后按时间正序返回，同毫秒按 id 正序")
    void findRecentMessagesReturnsLatestLimitInChronologicalOrder() {
        long conversationId =
                recordConversation(USER, Instant.parse("2026-03-01T10:00:00.000Z")).getId();
        Instant base = Instant.parse("2026-03-01T10:00:00.000Z");
        List<AssistantMessageEntity> inserted =
                List.of(
                        recordMessage(conversationId, AssistantMessageRole.USER, "m1"),
                        recordMessage(conversationId, AssistantMessageRole.ASSISTANT, "m2"),
                        recordMessage(conversationId, AssistantMessageRole.USER, "m3"),
                        recordMessage(conversationId, AssistantMessageRole.ASSISTANT, "m4"),
                        recordMessage(conversationId, AssistantMessageRole.USER, "m5"));
        for (int index = 0; index < inserted.size(); index++) {
            setCreatedAt(inserted.get(index).getId(), base.plusSeconds(index));
        }

        List<AssistantMessageEntity> latestThree =
                assistantStore.findRecentMessages(conversationId, 3);
        assertThat(latestThree)
                .extracting(AssistantMessageEntity::getContent)
                .containsExactly("m3", "m4", "m5");

        List<AssistantMessageEntity> all = assistantStore.findRecentMessages(conversationId, 10);
        assertThat(all)
                .extracting(AssistantMessageEntity::getContent)
                .containsExactly("m1", "m2", "m3", "m4", "m5");

        long tieConversationId =
                recordConversation(USER, Instant.parse("2026-03-02T10:00:00.000Z")).getId();
        AssistantMessageEntity tieFirst =
                recordMessage(tieConversationId, AssistantMessageRole.USER, "同刻先");
        AssistantMessageEntity tieSecond =
                recordMessage(tieConversationId, AssistantMessageRole.ASSISTANT, "同刻后");
        Instant sameMoment = Instant.parse("2026-03-02T10:00:00.000Z");
        setCreatedAt(tieFirst.getId(), sameMoment);
        setCreatedAt(tieSecond.getId(), sameMoment);

        assertThat(assistantStore.findRecentMessages(tieConversationId, 2))
                .extracting(AssistantMessageEntity::getContent)
                .containsExactly("同刻先", "同刻后");
    }

    @Test
    @DisplayName("最近消息只取指定会话，过滤已删除消息")
    void findRecentMessagesScopesConversationAndFiltersDeleted() {
        long conversationId =
                recordConversation(USER, Instant.parse("2026-03-01T10:00:00.000Z")).getId();
        long otherConversationId =
                recordConversation(USER, Instant.parse("2026-03-01T11:00:00.000Z")).getId();
        AssistantMessageEntity visible =
                recordMessage(conversationId, AssistantMessageRole.USER, "保留");
        AssistantMessageEntity deleted =
                recordMessage(conversationId, AssistantMessageRole.ASSISTANT, "已删除");
        recordMessage(otherConversationId, AssistantMessageRole.USER, "别的会话");
        jdbc.update(
                "UPDATE assistant_messages SET deleted_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse("2026-03-02T00:00:00.000Z")),
                deleted.getId());

        assertThat(assistantStore.findRecentMessages(conversationId, 10))
                .extracting(AssistantMessageEntity::getId)
                .containsExactly(visible.getId());
    }

    @Test
    @DisplayName("归属查询只认本人未删除会话：他人、不存在与已删除同形为空")
    void findOwnedConversationIsScopedToOwnerAndExcludesDeleted() {
        AssistantConversationEntity conversation =
                recordConversation(USER, Instant.parse("2026-03-01T10:00:00.000Z"));

        assertThat(assistantStore.findOwnedConversation(conversation.getId(), USER))
                .get()
                .extracting(AssistantConversationEntity::getUserId)
                .isEqualTo(USER);
        assertThat(assistantStore.findOwnedConversation(conversation.getId(), OTHER_USER))
                .isEmpty();
        assertThat(assistantStore.findOwnedConversation(conversation.getId() + 1, USER)).isEmpty();

        softDeleteConversation(conversation.getId());
        assertThat(assistantStore.findOwnedConversation(conversation.getId(), USER)).isEmpty();
    }

    @Test
    @DisplayName("touchConversation 只更新本人的未删除会话的 last_message_at")
    void touchConversationUpdatesOwnerVisibleRowOnly() {
        Instant initial = Instant.parse("2026-03-01T10:00:00.000Z");
        Instant touched = Instant.parse("2026-03-01T12:00:00.000Z");
        long conversationId = recordConversation(USER, initial).getId();
        long deletedId = recordConversation(USER, initial).getId();
        softDeleteConversation(deletedId);

        assistantStore.touchConversation(conversationId, OTHER_USER, touched);
        assertThat(assistantStore.findOwnedConversation(conversationId, USER))
                .get()
                .extracting(AssistantConversationEntity::getLastMessageAt)
                .isEqualTo(initial);

        assistantStore.touchConversation(conversationId, USER, touched);
        assertThat(assistantStore.findOwnedConversation(conversationId, USER))
                .get()
                .extracting(AssistantConversationEntity::getLastMessageAt)
                .isEqualTo(touched);

        assistantStore.touchConversation(deletedId, USER, touched);
        LocalDateTime deletedLastMessageAt =
                jdbc.queryForObject(
                        "SELECT last_message_at FROM assistant_conversations WHERE id = ?",
                        LocalDateTime.class,
                        deletedId);
        assertThat(deletedLastMessageAt)
                .isEqualTo(LocalDateTime.ofInstant(initial, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("saveAssistantReply 插入助手消息并更新会话 last_message_at")
    void saveAssistantReplyInsertsMessageAndTouchesConversation() {
        Instant initial = Instant.parse("2026-03-01T10:00:00.000Z");
        Instant repliedAt = Instant.parse("2026-03-01T10:00:05.000Z");
        long conversationId = recordConversation(USER, initial).getId();
        recordMessage(conversationId, AssistantMessageRole.USER, "你好");
        AssistantMessageEntity reply =
                message(conversationId, AssistantMessageRole.ASSISTANT, "你好，欢迎来到 WanderChina");

        assistantStore.saveAssistantReply(conversationId, USER, reply, repliedAt);

        assertThat(reply.getId()).isNotNull().isPositive();
        assertThat(reply.getCreatedAt()).isNotNull();
        assertThat(reply.getUpdatedAt()).isNotNull();
        assertThat(reply.getVersion()).isZero();
        assertThat(reply.getDeletedAt()).isNull();

        List<AssistantMessageEntity> messages =
                assistantStore.findRecentMessages(conversationId, 10);
        assertThat(messages)
                .extracting(AssistantMessageEntity::getRole)
                .containsExactly(AssistantMessageRole.USER, AssistantMessageRole.ASSISTANT);
        assertThat(messages.get(1).getId()).isEqualTo(reply.getId());
        assertThat(messages.get(1).getContent()).isEqualTo("你好，欢迎来到 WanderChina");

        assertThat(assistantStore.findOwnedConversation(conversationId, USER))
                .get()
                .extracting(AssistantConversationEntity::getLastMessageAt)
                .isEqualTo(repliedAt);
    }

    private AssistantConversationEntity recordConversation(long userId, Instant lastMessageAt) {
        AssistantConversationEntity conversation = new AssistantConversationEntity();
        conversation.setUserId(userId);
        conversation.setLastMessageAt(lastMessageAt);
        assistantStore.insertConversation(conversation);
        return conversation;
    }

    private AssistantMessageEntity recordMessage(
            long conversationId, AssistantMessageRole role, String content) {
        AssistantMessageEntity message = message(conversationId, role, content);
        assistantStore.insertMessage(message);
        return message;
    }

    private AssistantMessageEntity message(
            long conversationId, AssistantMessageRole role, String content) {
        AssistantMessageEntity message = new AssistantMessageEntity();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        return message;
    }

    private void softDeleteConversation(long conversationId) {
        jdbc.update(
                "UPDATE assistant_conversations SET deleted_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse("2026-03-02T00:00:00.000Z")),
                conversationId);
    }

    private void setCreatedAt(long messageId, Instant createdAt) {
        jdbc.update(
                "UPDATE assistant_messages SET created_at = ? WHERE id = ?",
                Timestamp.from(createdAt),
                messageId);
    }
}
