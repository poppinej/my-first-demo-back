package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.dto.PostListItemResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.entity.NotificationEntity;
import com.learn.app.entity.NotificationType;
import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import com.learn.app.support.FakeActorProfileStore;
import com.learn.app.support.FakeCollectStore;
import com.learn.app.support.FakeKnowledgeIndexer;
import com.learn.app.support.FakeNotificationStore;
import com.learn.app.support.FakePostStatsQuery;
import com.learn.app.support.FakePostStore;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收收藏的切换语义、一人一收、「我的收藏」可见性与收藏通知，不经过 HTTP 层。 */
class CollectServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.123Z");
    private static final String AUTHOR = "9";
    private static final long COLLECTOR = 7L;
    private static final long OTHER = 8L;

    private MutableClock clock;
    private FakePostStore postStore;
    private FakeCollectStore collects;
    private FakeNotificationStore notifications;
    private FakePostStatsQuery stats;
    private PostService posts;
    private CollectService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        postStore = new FakePostStore(clock);
        collects = new FakeCollectStore(clock, postStore);
        stats = new FakePostStatsQuery();
        posts = new PostService(postStore, stats, clock, new FakeKnowledgeIndexer());
        notifications = new FakeNotificationStore(clock);
        service =
                new CollectService(
                        collects,
                        posts,
                        new NotificationService(notifications, new FakeActorProfileStore(), clock));
    }

    @Test
    @DisplayName("首次收藏：建立关系，计数为 1")
    void firstCollectCreates() {
        long postId = publishedPost("标题");

        CollectService.CollectTally tally = service.collect(postId, COLLECTOR);

        assertThat(tally.userCollected()).isTrue();
        assertThat(tally.collectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("再次提交即取消：关系删除，计数回到 0")
    void sameCollectCancels() {
        long postId = publishedPost("标题");
        service.collect(postId, COLLECTOR);

        CollectService.CollectTally tally = service.collect(postId, COLLECTOR);

        assertThat(tally.userCollected()).isFalse();
        assertThat(tally.collectCount()).isZero();
        assertThat(collects.find(postId, COLLECTOR)).isEmpty();
    }

    @Test
    @DisplayName("取消后可重新收藏：计数回到首次收藏后的值")
    void recollectAfterCancel() {
        long postId = publishedPost("标题");
        service.collect(postId, COLLECTOR);
        service.collect(postId, COLLECTOR);

        CollectService.CollectTally tally = service.collect(postId, COLLECTOR);

        assertThat(tally.userCollected()).isTrue();
        assertThat(tally.collectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("并发撞唯一键按已存在处理，不把重复收藏误判为取消")
    void duplicateConflictIsTreatedAsExisting() {
        long postId = publishedPost("标题");
        collects.conflictOnNextInsert();

        CollectService.CollectTally tally = service.collect(postId, COLLECTOR);

        assertThat(tally.userCollected()).isTrue();
        assertThat(tally.collectCount()).isEqualTo(1);
        assertThat(collects.find(postId, COLLECTOR)).isPresent();
    }

    @Test
    @DisplayName("不同账号各记一条，计数累加")
    void differentCollectorsAccumulate() {
        long postId = publishedPost("标题");

        service.collect(postId, COLLECTOR);
        CollectService.CollectTally tally = service.collect(postId, OTHER);

        assertThat(tally.collectCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("可见性委托：本人草稿 40001，他人草稿与已删除帖子 404")
    void interactionVisibilityIsDelegated() {
        long ownDraft = draftPost();

        assertThatThrownBy(() -> service.collect(ownDraft, Long.parseLong(AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.BUSINESS_ERROR));

        assertThatThrownBy(() -> service.collect(ownDraft, COLLECTOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        long deleted = publishedPost("将被删除");
        posts.delete(deleted, AUTHOR);
        assertThatThrownBy(() -> service.collect(deleted, COLLECTOR))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("收藏写入一条通知：接收人是作者，操作者是收藏者，标题取自帖子")
    void collectRecordsNotification() {
        long postId = publishedPost("标题");

        service.collect(postId, COLLECTOR);

        assertThat(notifications.all()).hasSize(1);
        NotificationEntity saved = notifications.all().get(0);
        assertThat(saved.getType()).isEqualTo(NotificationType.POST_COLLECT);
        assertThat(saved.getRecipientId()).isEqualTo(Long.parseLong(AUTHOR));
        assertThat(saved.getActorId()).isEqualTo(COLLECTOR);
        assertThat(saved.getPostId()).isEqualTo(postId);
        assertThat(saved.getPostTitle()).isEqualTo("标题");
        assertThat(saved.getCommentId()).isNull();
        assertThat(saved.getReadAt()).isNull();
    }

    @Test
    @DisplayName("取消收藏后通知消失，重新收藏再写一条")
    void cancelRemovesNotification() {
        long postId = publishedPost("标题");
        service.collect(postId, COLLECTOR);

        service.collect(postId, COLLECTOR);
        assertThat(notifications.size()).isZero();

        service.collect(postId, COLLECTOR);
        assertThat(notifications.size()).isEqualTo(1);
    }

    @Test
    @DisplayName("作者收藏自己的帖子不产生通知")
    void selfCollectIsNotNotified() {
        long postId = publishedPost("标题");

        service.collect(postId, Long.parseLong(AUTHOR));

        assertThat(notifications.size()).isZero();
    }

    @Test
    @DisplayName("我的收藏默认每页 20 条，总数是可见收藏数")
    void mineDefaultsToTwentyPerPage() {
        for (int index = 0; index < 25; index++) {
            long postId = publishedPost("帖子" + index);
            clock.advance(Duration.ofSeconds(1));
            service.collect(postId, COLLECTOR);
        }

        PostPageResponse page = service.mine(COLLECTOR, 1, 20);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.total()).isEqualTo(25);
        assertThat(page.items()).hasSize(20);
    }

    @Test
    @DisplayName("我的收藏按收藏时间倒序，后收藏的排在前面")
    void mineOrdersByCollectTimeDescending() {
        long earlier = publishedPost("先收藏");
        clock.advance(Duration.ofMinutes(1));
        long later = publishedPost("后收藏");
        service.collect(earlier, COLLECTOR);
        clock.advance(Duration.ofMinutes(1));
        service.collect(later, COLLECTOR);

        PostPageResponse page = service.mine(COLLECTOR, 1, 20);

        assertThat(page.items())
                .extracting(PostListItemResponse::id)
                .containsExactly(String.valueOf(later), String.valueOf(earlier));
    }

    @Test
    @DisplayName("我的收藏列表项带三项互动计数")
    void mineItemsCarryInteractionCounts() {
        long postId = publishedPost("被统计");
        service.collect(postId, COLLECTOR);
        stats.put(postId, 1, 3, 2);

        PostListItemResponse item = service.mine(COLLECTOR, 1, 20).items().get(0);

        assertThat(item.commentCount()).isEqualTo(1);
        assertThat(item.upCount()).isEqualTo(3);
        assertThat(item.collectCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("已删除的帖子不出现在收藏列表且不计入总数")
    void mineExcludesDeletedPosts() {
        long kept = publishedPost("保留");
        long removed = publishedPost("删除");
        service.collect(kept, COLLECTOR);
        service.collect(removed, COLLECTOR);
        posts.delete(removed, AUTHOR);

        PostPageResponse page = service.mine(COLLECTOR, 1, 20);

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items())
                .extracting(PostListItemResponse::id)
                .containsExactly(String.valueOf(kept));
    }

    @Test
    @DisplayName("撤回为草稿的帖子不出现，重新发布后再次出现")
    void mineExcludesDraftsAndRestoresOnRepublish() {
        long postId = publishedPost("会撤回");
        service.collect(postId, COLLECTOR);
        PostEntity entity = postStore.findReadable(postId).orElseThrow();

        // 直接改 fake 里的帖子状态：等价于作者撤回为草稿，避免绕经更新请求的多字段语义。
        entity.setStatus(PostStatus.DRAFT);
        assertThat(service.mine(COLLECTOR, 1, 20).total()).isZero();

        entity.setStatus(PostStatus.PUBLISHED);
        entity.setPublishedAt(clock.instant());
        PostPageResponse restored = service.mine(COLLECTOR, 1, 20);

        assertThat(restored.total()).isEqualTo(1);
        assertThat(restored.items())
                .extracting(PostListItemResponse::id)
                .containsExactly(String.valueOf(postId));
    }

    @Test
    @DisplayName("我的收藏只含本人的收藏，他人的不出现")
    void mineOnlyReturnsOwnCollections() {
        long mine = publishedPost("我的");
        long others = publishedPost("他人的");
        service.collect(mine, COLLECTOR);
        service.collect(others, OTHER);

        PostPageResponse page = service.mine(COLLECTOR, 1, 20);

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items())
                .extracting(PostListItemResponse::id)
                .containsExactly(String.valueOf(mine));
    }

    private long publishedPost(String title) {
        return Long.parseLong(
                posts.create(
                                new PostCreateRequest(title, "正文", null, List.of(), "published"),
                                AUTHOR)
                        .id());
    }

    private long draftPost() {
        return Long.parseLong(
                posts.create(new PostCreateRequest("草稿", "正文", null, List.of(), null), AUTHOR)
                        .id());
    }
}
