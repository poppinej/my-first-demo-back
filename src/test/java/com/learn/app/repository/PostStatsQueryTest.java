package com.learn.app.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.entity.PostEntity;
import com.learn.app.entity.PostStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** 验收列表项互动计数的口径：评论含回复但排除软删除、点赞只数 up 票、未命中的标识补零。 */
@SpringBootTest
class PostStatsQueryTest {

    private static final Instant BASE = Instant.parse("2026-01-01T00:00:00Z");
    private static final AtomicLong IDS = new AtomicLong(8_600_000L);

    @Autowired private JpaPostStore posts;
    @Autowired private PostStatsQuery stats;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM post_comments");
        jdbc.update("DELETE FROM post_votes");
        jdbc.update("DELETE FROM post_collects");
        jdbc.update("DELETE FROM posts");
    }

    @Test
    @DisplayName("无互动的帖子三个计数都是 0")
    void missingInteractionsCountAsZero() {
        long quiet = insertPost("安静");

        Map<Long, PostStats> result = stats.countByPostIds(List.of(quiet));

        assertThat(result.get(quiet)).isEqualTo(PostStats.ZERO);
    }

    @Test
    @DisplayName("评论含回复，软删除的不计")
    void countsLiveCommentsIncludingReplies() {
        long postId = insertPost("有评论");
        long rootId = insertComment(postId, 4101L, "顶层", null);
        insertComment(postId, 4102L, "回复一", rootId);
        long removed = insertComment(postId, 4103L, "会被删除", null);
        jdbc.update("UPDATE post_comments SET deleted_at = NOW(3) WHERE id = ?", removed);

        assertThat(stats.countByPostIds(List.of(postId)).get(postId).commentCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("只有 up 票计入点赞数，down 票不计")
    void countsOnlyUpVotes() {
        long postId = insertPost("有投票");
        insertVote(postId, 4201L, "up");
        insertVote(postId, 4202L, "up");
        insertVote(postId, 4203L, "down");

        assertThat(stats.countByPostIds(List.of(postId)).get(postId).upCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("取消投票与取消收藏后计数回到 0")
    void cancelledRelationsStopCounting() {
        long postId = insertPost("关系可撤销");
        insertVote(postId, 4301L, "up");
        insertCollect(postId, 4301L);

        jdbc.update("DELETE FROM post_votes WHERE post_id = ? AND user_id = ?", postId, 4301L);
        jdbc.update("DELETE FROM post_collects WHERE post_id = ? AND user_id = ?", postId, 4301L);

        PostStats after = stats.countByPostIds(List.of(postId)).get(postId);
        assertThat(after.upCount()).isZero();
        assertThat(after.collectCount()).isZero();
    }

    private long insertPost(String title) {
        PostEntity post = new PostEntity();
        post.setAuthorId(1001L);
        post.setTitle(title);
        post.setContent(title + " 的正文");
        post.setTags(List.of("city"));
        post.setStatus(PostStatus.PUBLISHED);
        post.setPublishedAt(BASE);
        return posts.insert(post).getId();
    }

    private long insertComment(long postId, long authorId, String content, Long parentId) {
        long id = IDS.incrementAndGet();
        jdbc.update(
                "INSERT INTO post_comments (id, post_id, author_id, content, parent_comment_id)"
                        + " VALUES (?, ?, ?, ?, ?)",
                id,
                postId,
                authorId,
                content,
                parentId);
        return id;
    }

    private void insertVote(long postId, long userId, String type) {
        jdbc.update(
                "INSERT INTO post_votes (id, post_id, user_id, vote_type) VALUES (?, ?, ?, ?)",
                IDS.incrementAndGet(),
                postId,
                userId,
                type);
    }

    private void insertCollect(long postId, long userId) {
        jdbc.update(
                "INSERT INTO post_collects (id, post_id, user_id) VALUES (?, ?, ?)",
                IDS.incrementAndGet(),
                postId,
                userId);
    }
}
