package com.learn.app.repository;

import com.learn.app.entity.VoteType;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 互动计数的 MySQL 实现：三条 {@code GROUP BY post_id} 聚合，未命中的标识补零。
 *
 * <p>计数依赖既有索引前缀（{@code UNIQUE(post_id, user_id)} 与 {@code (post_id, parent_comment_id, deleted_at,
 * created_at)}），本次不新增迁移（design D10）。
 */
@Repository
public class JpaPostStatsQuery implements PostStatsQuery {

    private final PostCommentJpaRepository comments;
    private final PostVoteJpaRepository votes;
    private final PostCollectJpaRepository collects;

    public JpaPostStatsQuery(
            PostCommentJpaRepository comments,
            PostVoteJpaRepository votes,
            PostCollectJpaRepository collects) {
        this.comments = comments;
        this.votes = votes;
        this.collects = collects;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, PostStats> countByPostIds(Collection<Long> postIds) {
        if (postIds == null || postIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, long[]> counts = new HashMap<>();
        for (Long postId : postIds) {
            counts.put(postId, new long[3]);
        }
        merge(comments.countByPostIds(postIds), counts, 0);
        merge(votes.countByPostIds(postIds, VoteType.UP), counts, 1);
        merge(collects.countByPostIds(postIds), counts, 2);

        Map<Long, PostStats> result = new HashMap<>();
        counts.forEach(
                (postId, values) ->
                        result.put(postId, new PostStats(values[0], values[1], values[2])));
        return Map.copyOf(result);
    }

    /** 聚合行形如 {@code [postId, count]}；不在本页的标识直接丢弃。 */
    private void merge(List<Object[]> rows, Map<Long, long[]> counts, int index) {
        for (Object[] row : rows) {
            long[] target = counts.get(((Number) row[0]).longValue());
            if (target != null) {
                target[index] = ((Number) row[1]).longValue();
            }
        }
    }
}
