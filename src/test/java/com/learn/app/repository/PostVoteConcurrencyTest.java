package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.dto.PostCreateRequest;
import com.learn.app.entity.PostVoteEntity;
import com.learn.app.entity.VoteType;
import com.learn.app.service.PostService;
import com.learn.app.service.VoteService;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验收「一人一票由数据库约束保证」：真实库 + 真实唯一键下，同一账号的两个并发同向请求只留一条记录。
 *
 * <p>为什么要在测试装配里加一层屏障：切换语义让"串行的两次相同投票"合法地变成取消。若两个请求没有真正同时读到 "无票"，用例就会退化成在验证取消逻辑。屏障保证两个线程都完成 {@code
 * find} 之后才继续，使竞态确定发生。
 */
@SpringBootTest
class PostVoteConcurrencyTest {

    private static final long VOTER = 9301L;
    private static final String AUTHOR = "9401";

    @TestConfiguration
    static class RacingStoreConfig {

        /** 替换默认实现：加屏障后仍委派给真实的 {@link JpaPostVoteStore}，唯一键与事务都是真的。 */
        @Bean
        @Primary
        PostVoteStore racingVoteStore(JpaPostVoteStore real) {
            return new RacingVoteStore(real);
        }
    }

    @Autowired private VoteService votes;
    @Autowired private PostService posts;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("并发两次相同投票：只留一条记录，且不把重复投票误判为取消")
    void concurrentSameVoteKeepsOneRow() throws Exception {
        long postId = publishedPost();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<VoteService.VoteTally> first =
                    pool.submit(() -> votes.vote(postId, VoteType.UP, VOTER));
            Future<VoteService.VoteTally> second =
                    pool.submit(() -> votes.vote(postId, VoteType.UP, VOTER));

            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        Long rows =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM post_votes WHERE post_id = ? AND user_id = ?",
                        Long.class,
                        postId,
                        VOTER);
        assertThat(rows).isEqualTo(1L);

        VoteService.VoteTally tally = votes.tally(postId, VOTER);
        assertThat(tally.userVote()).isEqualTo(VoteType.UP);
        assertThat(tally.upCount()).isEqualTo(1);
    }

    private long publishedPost() {
        return Long.parseLong(
                posts.create(
                                new PostCreateRequest("并发", "正文", null, List.of(), "published"),
                                AUTHOR)
                        .id());
    }

    /** 只拦截投票路径上的前两次 {@code find}，之后的读取（统计）直接委派。 */
    private static final class RacingVoteStore implements PostVoteStore {

        private static final int RACING_FINDS = 2;

        private final PostVoteStore delegate;
        private final CyclicBarrier barrier = new CyclicBarrier(RACING_FINDS);
        private final AtomicInteger finds = new AtomicInteger();

        private RacingVoteStore(PostVoteStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<PostVoteEntity> find(long postId, long userId) {
            if (finds.getAndIncrement() < RACING_FINDS) {
                awaitBarrier();
            }
            return delegate.find(postId, userId);
        }

        @Override
        public void insert(PostVoteEntity vote) {
            delegate.insert(vote);
        }

        @Override
        public void changeType(PostVoteEntity vote, VoteType type) {
            delegate.changeType(vote, type);
        }

        @Override
        public boolean delete(long postId, long userId) {
            return delegate.delete(postId, userId);
        }

        @Override
        public long count(long postId, VoteType type) {
            return delegate.count(postId, type);
        }

        private void awaitBarrier() {
            try {
                barrier.await(10, TimeUnit.SECONDS);
            } catch (Exception broken) {
                throw new IllegalStateException("并发屏障没有被双方同时到达", broken);
            }
        }
    }
}
