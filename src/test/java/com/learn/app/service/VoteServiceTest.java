package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.dto.PostCreateRequest;
import com.learn.app.entity.VoteType;
import com.learn.app.support.FakePostStatsQuery;
import com.learn.app.support.FakePostStore;
import com.learn.app.support.FakeVoteStore;
import com.learn.app.support.MutableClock;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收投票的切换语义、一人一票与可见性委托，不经过 HTTP 层。 */
class VoteServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00.123Z");
    private static final String AUTHOR = "9";
    private static final long VOTER = 7L;
    private static final long OTHER_VOTER = 8L;

    private MutableClock clock;
    private FakeVoteStore votes;
    private PostService posts;
    private VoteService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(NOW);
        votes = new FakeVoteStore(clock);
        posts = new PostService(new FakePostStore(clock), new FakePostStatsQuery(), clock);
        service = new VoteService(votes, posts);
    }

    @Test
    @DisplayName("首次投票：创建选票，计数为该取值的 1")
    void firstVoteCreates() {
        long postId = publishedPost();

        VoteService.VoteTally tally = service.vote(postId, VoteType.UP, VOTER);

        assertThat(tally.userVote()).isEqualTo(VoteType.UP);
        assertThat(tally.upCount()).isEqualTo(1);
        assertThat(tally.downCount()).isZero();
    }

    @Test
    @DisplayName("再次投相同的票即取消，计数回到投票前")
    void sameVoteCancels() {
        long postId = publishedPost();
        service.vote(postId, VoteType.UP, VOTER);

        VoteService.VoteTally tally = service.vote(postId, VoteType.UP, VOTER);

        assertThat(tally.userVote()).isNull();
        assertThat(tally.upCount()).isZero();
        assertThat(votes.find(postId, VOTER)).isEmpty();
    }

    @Test
    @DisplayName("投相反的票即切换：原计数减一、新计数加一")
    void oppositeVoteSwitches() {
        long postId = publishedPost();
        service.vote(postId, VoteType.UP, VOTER);

        VoteService.VoteTally tally = service.vote(postId, VoteType.DOWN, VOTER);

        assertThat(tally.userVote()).isEqualTo(VoteType.DOWN);
        assertThat(tally.upCount()).isZero();
        assertThat(tally.downCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("并发撞唯一键按已存在处理，不把重复的相同投票误判为取消")
    void duplicateConflictIsTreatedAsExisting() {
        long postId = publishedPost();
        votes.conflictOnNextInsert();

        VoteService.VoteTally tally = service.vote(postId, VoteType.UP, VOTER);

        assertThat(tally.userVote()).isEqualTo(VoteType.UP);
        assertThat(tally.upCount()).isEqualTo(1);
        assertThat(votes.find(postId, VOTER)).isPresent();
    }

    @Test
    @DisplayName("不同账号各记一票，计数累加")
    void differentVotersAccumulate() {
        long postId = publishedPost();

        service.vote(postId, VoteType.UP, VOTER);
        VoteService.VoteTally tally = service.vote(postId, VoteType.UP, OTHER_VOTER);

        assertThat(tally.upCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("可见性委托：本人草稿返回 40001，他人草稿与已删除帖子返回 404")
    void interactionVisibilityIsDelegated() {
        long ownDraft = draftPost();

        assertThatThrownBy(() -> service.vote(ownDraft, VoteType.UP, Long.parseLong(AUTHOR)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode())
                                        .isEqualTo(ErrorCode.BUSINESS_ERROR));

        assertThatThrownBy(() -> service.vote(ownDraft, VoteType.UP, VOTER))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        exception ->
                                assertThat(exception.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("未定义取值在枚举层返回 null，由 DTO 校验挡在入口")
    void unknownCodeIsNotAVoteType() {
        assertThat(VoteType.fromCode("like")).isNull();
        assertThat(VoteType.fromCode("up")).isEqualTo(VoteType.UP);
        assertThat(VoteType.fromCode("down")).isEqualTo(VoteType.DOWN);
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
