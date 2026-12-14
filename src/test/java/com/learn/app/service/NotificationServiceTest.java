package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.NotificationPageResponse;
import com.learn.app.dto.NotificationResponse;
import com.learn.app.dto.ReadAllResponse;
import com.learn.app.dto.UnreadCountResponse;
import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import com.learn.app.support.FakeActorProfileStore;
import com.learn.app.support.FakeNotificationStore;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 验收通知的写入与读取口径：自操作不通知自己、写入失败只落到调用方的 catch 里、列表十一键与展示名回退、标读不改写首次时间。
 *
 * <p>不经过 HTTP 与数据库：真 SQL 口径由 {@code JpaNotificationStoreTest} 覆盖。
 */
class NotificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.123Z");
    private static final long RECIPIENT = 7L;
    private static final long ACTOR = 8L;
    private static final long POST = 100L;

    private FakeNotificationStore store;
    private FakeActorProfileStore profiles;
    private MutableClock clock;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        store = new FakeNotificationStore(clock);
        profiles = new FakeActorProfileStore();
        service = new NotificationService(store, profiles, clock);
    }

    @Test
    @DisplayName("操作者就是接收人时不插入：自己的动作不通知自己")
    void recordSkipsSelfAction() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, RECIPIENT, POST, "标题", null);

        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("正常写入一条未读通知：字段与入参一致，readAt 为空")
    void recordInsertsUnread() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "旅行攻略", null);

        assertThat(store.size()).isEqualTo(1);
        NotificationEntity saved = store.all().get(0);
        assertThat(saved.getRecipientId()).isEqualTo(RECIPIENT);
        assertThat(saved.getActorId()).isEqualTo(ACTOR);
        assertThat(saved.getType()).isEqualTo(NotificationType.POST_VOTE);
        assertThat(saved.getPostId()).isEqualTo(POST);
        assertThat(saved.getPostTitle()).isEqualTo("旅行攻略");
        assertThat(saved.getCommentId()).isNull();
        assertThat(saved.getReadAt()).isNull();
    }

    @Test
    @DisplayName("回复类通知带出新回复标识，其余类型保持为空")
    void recordKeepsCommentIdOnlyForReply() {
        service.record(NotificationType.COMMENT_REPLY, RECIPIENT, ACTOR, POST, "旅行攻略", 55L);
        service.record(NotificationType.POST_COMMENT, RECIPIENT, ACTOR, POST, "旅行攻略", null);

        assertThat(store.all())
                .extracting(NotificationEntity::getCommentId)
                .containsExactly(55L, null);
    }

    @Test
    @DisplayName("撤销按来源删除对应行，其他类型的条目不受影响")
    void revokeDeletesMatchingRow() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "标题", null);
        service.record(NotificationType.POST_COLLECT, RECIPIENT, ACTOR, POST, "标题", null);

        service.revoke(RECIPIENT, ACTOR, NotificationType.POST_VOTE, POST);

        assertThat(store.all())
                .extracting(NotificationEntity::getType)
                .containsExactly(NotificationType.POST_COLLECT);
    }

    @Test
    @DisplayName("撤销不存在的通知不报错：重复取消点赞不应影响主操作")
    void revokeMissingIsNoop() {
        assertThatCode(() -> service.revoke(RECIPIENT, ACTOR, NotificationType.POST_VOTE, POST))
                .doesNotThrowAnyException();
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("写入失败被调用方捕获后不外抛：主操作的结果不受通知影响")
    void writeFailureIsContainedByCaller() {
        store.failOnNextInsert();

        assertThatCode(
                        () ->
                                mainOperation(
                                        () ->
                                                service.record(
                                                        NotificationType.POST_VOTE,
                                                        RECIPIENT,
                                                        ACTOR,
                                                        POST,
                                                        "标题",
                                                        null)))
                .doesNotThrowAnyException();
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("列表每项恰为十一键：标识字符串化，未读条目 read=false 且 readAt 为空")
    void listMapsFlatElevenKeys() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "旅行攻略", null);

        NotificationPageResponse page = service.list(RECIPIENT, 1, 20);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items()).hasSize(1);
        NotificationResponse item = page.items().get(0);
        assertThat(item.type()).isEqualTo("post_vote");
        assertThat(item.read()).isFalse();
        assertThat(item.readAt()).isNull();
        assertThat(item.createdAt()).isEqualTo("2026-01-01T00:00:00.123Z");
        assertThat(item.actorId()).isEqualTo(String.valueOf(ACTOR));
        assertThat(item.postId()).isEqualTo(String.valueOf(POST));
        assertThat(item.postTitle()).isEqualTo("旅行攻略");
        assertThat(item.commentId()).isNull();
        assertThat(item.actorAvatar()).isNull();
    }

    @Test
    @DisplayName("展示名优先取昵称，无昵称回退为「用户」加标识后六位")
    void displayNamePrefersNicknameThenFallsBack() {
        profiles.withNickname(ACTOR, "山野旅人");
        service.record(NotificationType.POST_COLLECT, RECIPIENT, ACTOR, POST, "标题", null);
        service.record(NotificationType.POST_VOTE, RECIPIENT, 89012345L, POST, "标题", null);

        assertThat(service.list(RECIPIENT, 1, 20).items())
                .extracting(NotificationResponse::actorName)
                .containsExactly("用户012345", "山野旅人");
    }

    @Test
    @DisplayName("列表隔开两位接收人：只返回自己的通知")
    void listIsScopedToRecipient() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "标题", null);
        service.record(NotificationType.POST_VOTE, ACTOR, RECIPIENT, POST, "别人的", null);

        NotificationPageResponse page = service.list(RECIPIENT, 1, 20);

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items()).extracting(NotificationResponse::postTitle).containsExactly("标题");
    }

    @Test
    @DisplayName("首次标读后未读数减一，条目转为已读并带上首次标读时刻")
    void markReadReturnsRemainingUnread() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "标题", null);
        service.record(NotificationType.POST_COLLECT, RECIPIENT, ACTOR, POST, "标题", null);
        String id = service.list(RECIPIENT, 1, 20).items().get(0).id();

        UnreadCountResponse after = service.markRead(Long.parseLong(id), RECIPIENT);

        assertThat(after.unreadCount()).isEqualTo(1);
        assertThat(service.list(RECIPIENT, 1, 20).items().get(0).read()).isTrue();
        assertThat(service.list(RECIPIENT, 1, 20).items().get(0).readAt())
                .isEqualTo("2026-01-01T00:00:00.123Z");
    }

    @Test
    @DisplayName("重复标读不改写首次标读时间，未读数不变")
    void markReadTwiceKeepsFirstTimestamp() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "标题", null);
        String id = service.list(RECIPIENT, 1, 20).items().get(0).id();
        service.markRead(Long.parseLong(id), RECIPIENT);
        clock.advance(Duration.ofMinutes(5));

        UnreadCountResponse again = service.markRead(Long.parseLong(id), RECIPIENT);

        assertThat(again.unreadCount()).isZero();
        assertThat(service.list(RECIPIENT, 1, 20).items().get(0).readAt())
                .isEqualTo("2026-01-01T00:00:00.123Z");
    }

    @Test
    @DisplayName("标读他人通知与不存在的标识同形 404，他人通知的已读状态不变")
    void markReadForeignOrUnknownIsNotFound() {
        service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "标题", null);
        String id = service.list(RECIPIENT, 1, 20).items().get(0).id();

        assertThatThrownBy(() -> service.markRead(Long.parseLong(id), ACTOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.markRead(987654321L, RECIPIENT))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        assertThat(service.list(RECIPIENT, 1, 20).items().get(0).read()).isFalse();
    }

    @Test
    @DisplayName("全部标读返回本次改变状态的条数，重复调用返回 0")
    void markAllReadReturnsUpdatedCount() {
        for (int index = 0; index < 3; index++) {
            service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "标题", null);
        }

        ReadAllResponse first = service.markAllRead(RECIPIENT);
        ReadAllResponse second = service.markAllRead(RECIPIENT);

        assertThat(first.updatedCount()).isEqualTo(3);
        assertThat(second.updatedCount()).isZero();
        assertThat(service.unreadCount(RECIPIENT).unreadCount()).isZero();
    }

    @Test
    @DisplayName("未读计数只数未读条目：写入三条后计 3，标读一条后计 2")
    void unreadCountCountsOnlyUnread() {
        for (int index = 0; index < 3; index++) {
            service.record(NotificationType.POST_VOTE, RECIPIENT, ACTOR, POST, "标题", null);
        }
        assertThat(service.unreadCount(RECIPIENT).unreadCount()).isEqualTo(3);

        String id = service.list(RECIPIENT, 1, 20).items().get(0).id();
        service.markRead(Long.parseLong(id), RECIPIENT);

        assertThat(service.unreadCount(RECIPIENT).unreadCount()).isEqualTo(2);
    }

    /** 模拟调用方的写法：通知失败只记日志，主操作照常返回。 */
    private void mainOperation(Runnable notification) {
        try {
            notification.run();
        } catch (RuntimeException ignored) {
            // 真实实现在这里记 WARN，不向上抛。
        }
    }
}
