package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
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
 * 验收 {@code notifications} 的 SQL 口径：插入即未读、按接收人倒序分页、未读计数、已读时间只写一次与撤销物理删行。
 *
 * <p>{@code NotificationServiceTest} 用 fake store 验证业务口径，覆盖不到真实 SQL 与迁移脚本；这里的断言与 {@code
 * user-notifications-api} 的场景一一对应。
 */
@SpringBootTest
class JpaNotificationStoreTest {

    private static final long RECIPIENT = 9_701L;
    private static final long OTHER_RECIPIENT = 9_702L;
    private static final long ACTOR = 9_703L;

    @Autowired private NotificationStore notifications;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void cleanNotifications() {
        jdbc.update("DELETE FROM notifications");
    }

    @Test
    @DisplayName("插入即未读：readAt 为空，审计时间由数据库写入")
    void insertStartsUnread() {
        NotificationEntity saved =
                record(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_001L, "标题");

        assertThat(saved.getId()).isNotNull().isPositive();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getReadAt()).isNull();
        assertThat(saved.getDeletedAt()).isNull();
        assertThat(saved.getVersion()).isZero();

        Long rows =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE id = ?",
                        Long.class,
                        saved.getId());
        assertThat(rows).isEqualTo(1L);
    }

    @Test
    @DisplayName("按接收人分页与倒序：只含本人通知，新近在前，总数是本人通知数")
    void pagesOwnNotificationsNewestFirst() {
        long first = recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_101L, "先");
        long second = recordId(RECIPIENT, ACTOR, NotificationType.POST_COMMENT, 5_102L, "后");
        recordId(OTHER_RECIPIENT, ACTOR, NotificationType.POST_COLLECT, 5_103L, "别人的");

        NotificationPageResult page = notifications.findForRecipient(RECIPIENT, 1, 20);

        assertThat(page.total()).isEqualTo(2);
        assertThat(page.items())
                .extracting(NotificationEntity::getId)
                .containsExactly(second, first);
    }

    @Test
    @DisplayName("分页越界返回空清单但总数不变")
    void pageBeyondTotalIsEmpty() {
        recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_201L, "唯一一条");

        NotificationPageResult beyond = notifications.findForRecipient(RECIPIENT, 3, 20);

        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.total()).isEqualTo(1);
    }

    @Test
    @DisplayName("未读计数只统计 read_at 为空的本人通知")
    void countsUnreadOnly() {
        recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_301L, "未读一");
        recordId(RECIPIENT, ACTOR, NotificationType.POST_COMMENT, 5_302L, "未读二");
        long read = recordId(RECIPIENT, ACTOR, NotificationType.POST_COLLECT, 5_303L, "会标读");
        notifications.markRead(read, RECIPIENT, Instant.parse("2026-01-01T00:00:00.123Z"));
        recordId(OTHER_RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_304L, "别人的未读");

        assertThat(notifications.countUnread(RECIPIENT)).isEqualTo(2);
        assertThat(notifications.countUnread(OTHER_RECIPIENT)).isEqualTo(1);
    }

    @Test
    @DisplayName("单条标读只写一次：已读行再次标读受影响 0 行，时间保持首次值")
    void markReadWritesOnce() {
        long id = recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_401L, "标读");
        Instant first = Instant.parse("2026-01-01T00:00:00.123Z");

        assertThat(notifications.markRead(id, RECIPIENT, first)).isTrue();
        assertThat(notifications.markRead(id, RECIPIENT, first.plusSeconds(60))).isFalse();

        NotificationEntity stored = notifications.find(id, RECIPIENT).orElseThrow();
        assertThat(stored.getReadAt()).isEqualTo(first);
        assertThat(stored.getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("标读只认接收人：他人标识查不到，也不改行")
    void markReadIsScopedToRecipient() {
        long id = recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_501L, "归属");

        assertThat(notifications.find(id, OTHER_RECIPIENT)).isEmpty();
        assertThat(notifications.markRead(id, OTHER_RECIPIENT, Instant.now())).isFalse();
        assertThat(notifications.countUnread(RECIPIENT)).isEqualTo(1);
    }

    @Test
    @DisplayName("全部标读返回受影响行数，重复调用为 0 且不改已读时间")
    void markAllReadReturnsAffectedRows() {
        recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_601L, "一");
        recordId(RECIPIENT, ACTOR, NotificationType.POST_COMMENT, 5_602L, "二");
        recordId(RECIPIENT, ACTOR, NotificationType.POST_COLLECT, 5_603L, "三");
        recordId(OTHER_RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_604L, "别人的");
        Instant markedAt = Instant.parse("2026-01-01T00:00:00.123Z");

        assertThat(notifications.markAllRead(RECIPIENT, markedAt)).isEqualTo(3);
        assertThat(notifications.markAllRead(RECIPIENT, markedAt.plusSeconds(60))).isZero();
        assertThat(notifications.countUnread(RECIPIENT)).isZero();

        List<LocalDateTime> readAts =
                jdbc.queryForList(
                        "SELECT read_at FROM notifications WHERE recipient_id = ?",
                        LocalDateTime.class,
                        RECIPIENT);
        assertThat(readAts).containsOnly(LocalDateTime.ofInstant(markedAt, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("按来源撤销物理删行：只删同一 post_id、actor_id、type 的行")
    void revokeDeletesRowPhysically() {
        long target = recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_701L, "目标");
        long otherType = recordId(RECIPIENT, ACTOR, NotificationType.POST_COLLECT, 5_701L, "另一类型");
        long otherPost = recordId(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_702L, "别的帖子");

        assertThat(notifications.revoke(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_701L))
                .isTrue();

        Long remaining =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM notifications WHERE id = ?", Long.class, target);
        assertThat(remaining).isZero();
        assertThat(notifications.find(target, RECIPIENT)).isEmpty();
        assertThat(notifications.find(otherType, RECIPIENT)).isPresent();
        assertThat(notifications.find(otherPost, RECIPIENT)).isPresent();
    }

    @Test
    @DisplayName("撤销不存在的通知返回 false，不报错")
    void revokeMissingIsNoOp() {
        assertThat(notifications.revoke(RECIPIENT, ACTOR, NotificationType.POST_VOTE, 5_801L))
                .isFalse();
    }

    private NotificationEntity record(
            long recipientId, long actorId, NotificationType type, long postId, String title) {
        NotificationEntity notification = new NotificationEntity();
        notification.setRecipientId(recipientId);
        notification.setActorId(actorId);
        notification.setType(type);
        notification.setPostId(postId);
        notification.setPostTitle(title);
        notifications.insert(notification);
        return notification;
    }

    private long recordId(
            long recipientId, long actorId, NotificationType type, long postId, String title) {
        return record(recipientId, actorId, type, postId, title).getId();
    }
}
