package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.dto.PostInteractionResponse;
import com.learn.app.dto.PostPageResponse;
import com.learn.app.entity.VoteType;
import com.learn.app.support.FakeActorProfileStore;
import com.learn.app.support.FakeCollectStore;
import com.learn.app.support.FakeKnowledgeIndexer;
import com.learn.app.support.FakeNotificationStore;
import com.learn.app.support.FakePostStatsQuery;
import com.learn.app.support.FakePostStore;
import com.learn.app.support.FakeVoteStore;
import com.learn.app.support.MutableClock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收互动快照的组装口径：三份计数、个人状态、宽容凭证与可见性委托，不经过 HTTP 层。 */
class PostInteractionServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.123Z");
    private static final String AUTHOR = "9";
    private static final long VIEWER = 7L;
    private static final long OTHER = 8L;

    private MutableClock clock;
    private FakePostStore postStore;
    private FakeVoteStore voteStore;
    private FakeCollectStore collectStore;
    private FakePostStatsQuery stats;
    private PostService posts;
    private VoteService votes;
    private CollectService collects;
    private PostInteractionService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        postStore = new FakePostStore(clock);
        voteStore = new FakeVoteStore(clock);
        collectStore = new FakeCollectStore(clock, postStore);
        stats = new FakePostStatsQuery();
        posts = new PostService(postStore, stats, clock, new FakeKnowledgeIndexer());
        NotificationService notifications =
                new NotificationService(
                        new FakeNotificationStore(clock), new FakeActorProfileStore(), clock);
        votes = new VoteService(voteStore, posts, notifications);
        collects = new CollectService(collectStore, posts, notifications);
        service = new PostInteractionService(posts, votes, collects);
    }

    @Test
    @DisplayName("我的收藏列表项带三项互动计数")
    void myCollectionsItemsCarryInteractionCounts() {
        long postId = publishedPost();
        collects.collect(postId, VIEWER);
        stats.put(postId, 2, 4, 1);

        PostPageResponse page = service.myCollections(VIEWER, 1, 20);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).commentCount()).isEqualTo(2);
        assertThat(page.items().get(0).upCount()).isEqualTo(4);
        assertThat(page.items().get(0).collectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("匿名快照：计数真实，个人状态为空")
    void anonymousSnapshotShowsCountsOnly() {
        long postId = publishedPost();
        votes.vote(postId, VoteType.UP, OTHER);
        collects.collect(postId, OTHER);

        PostInteractionResponse snapshot = service.snapshot(postId, Optional.empty());

        assertThat(snapshot.upCount()).isEqualTo(1);
        assertThat(snapshot.downCount()).isZero();
        assertThat(snapshot.collectCount()).isEqualTo(1);
        assertThat(snapshot.userVote()).isNull();
        assertThat(snapshot.userCollected()).isFalse();
    }

    @Test
    @DisplayName("已投票账号的快照带出自己的票")
    void snapshotIncludesOwnVote() {
        long postId = publishedPost();
        votes.vote(postId, VoteType.UP, VIEWER);

        PostInteractionResponse snapshot =
                service.snapshot(postId, Optional.of(String.valueOf(VIEWER)));

        assertThat(snapshot.userVote()).isEqualTo("up");
    }

    @Test
    @DisplayName("已收藏账号的快照带出自己的收藏状态")
    void snapshotIncludesOwnCollection() {
        long postId = publishedPost();
        collects.collect(postId, VIEWER);

        PostInteractionResponse snapshot =
                service.snapshot(postId, Optional.of(String.valueOf(VIEWER)));

        assertThat(snapshot.userCollected()).isTrue();
        assertThat(snapshot.collectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("坏凭证按匿名处理，不抛错")
    void malformedCredentialIsAnonymous() {
        long postId = publishedPost();

        PostInteractionResponse snapshot = service.snapshot(postId, Optional.of("not-a-number"));

        assertThat(snapshot.userVote()).isNull();
        assertThat(snapshot.userCollected()).isFalse();
    }

    @Test
    @DisplayName("已删除帖子与不存在的标识同形 404")
    void deletedPostIs404() {
        long postId = publishedPost();
        posts.delete(postId, AUTHOR);

        assertThatThrownBy(() -> service.snapshot(postId, Optional.empty()))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("他人草稿 404；作者本人草稿可读")
    void draftVisibilityMatchesDetailPage() {
        long draft = draftPost();

        assertThatThrownBy(() -> service.snapshot(draft, Optional.of(String.valueOf(VIEWER))))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        PostInteractionResponse own = service.snapshot(draft, Optional.of(AUTHOR));
        assertThat(own.upCount()).isZero();
    }

    @Test
    @DisplayName("投票响应与紧随的读取逐字相同，且带出收藏状态")
    void voteReturnsSameSnapshotAsRead() {
        long postId = publishedPost();
        collects.collect(postId, VIEWER);

        PostInteractionResponse afterVote = service.vote(postId, "up", VIEWER);
        PostInteractionResponse read =
                service.snapshot(postId, Optional.of(String.valueOf(VIEWER)));

        assertThat(afterVote).isEqualTo(read);
        assertThat(afterVote.userVote()).isEqualTo("up");
        assertThat(afterVote.userCollected()).isTrue();
    }

    @Test
    @DisplayName("收藏响应与紧随的读取逐字相同，且带出投票状态")
    void collectReturnsSameSnapshotAsRead() {
        long postId = publishedPost();
        votes.vote(postId, VoteType.DOWN, VIEWER);

        PostInteractionResponse afterCollect = service.collect(postId, VIEWER);
        PostInteractionResponse read =
                service.snapshot(postId, Optional.of(String.valueOf(VIEWER)));

        assertThat(afterCollect).isEqualTo(read);
        assertThat(afterCollect.userVote()).isEqualTo("down");
        assertThat(afterCollect.userCollected()).isTrue();
    }

    @Test
    @DisplayName("未定义的投票取值抛 40000")
    void unknownVoteTypeIsRejected() {
        long postId = publishedPost();

        assertThatThrownBy(() -> service.vote(postId, "like", VIEWER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.INVALID_PARAM));
    }

    private long publishedPost() {
        return Long.parseLong(
                posts.create(
                                new PostCreateRequest("标题", "正文", null, List.of(), "published"),
                                AUTHOR)
                        .id());
    }

    private long draftPost() {
        return Long.parseLong(
                posts.create(new PostCreateRequest("草稿", "正文", null, List.of(), null), AUTHOR)
                        .id());
    }
}
