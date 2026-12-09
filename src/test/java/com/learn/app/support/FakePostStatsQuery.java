package com.learn.app.support;

import com.learn.app.repository.PostStats;
import com.learn.app.repository.PostStatsQuery;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 测试用的计数源：按帖子标识预置三个计数，未预置的按 0 计。 */
public class FakePostStatsQuery implements PostStatsQuery {

    private final Map<Long, PostStats> stats = new ConcurrentHashMap<>();

    /** 预置某篇帖子的三项计数。 */
    public void put(long postId, long commentCount, long upCount, long collectCount) {
        stats.put(postId, new PostStats(commentCount, upCount, collectCount));
    }

    @Override
    public Map<Long, PostStats> countByPostIds(Collection<Long> postIds) {
        Map<Long, PostStats> result = new HashMap<>();
        for (Long postId : postIds) {
            result.put(postId, stats.getOrDefault(postId, PostStats.ZERO));
        }
        return result;
    }
}
