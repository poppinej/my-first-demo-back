package com.learn.app.repository;

import java.util.Collection;
import java.util.Map;

/**
 * 一页帖子的互动计数入口。
 *
 * <p>按页批量取而不是逐帖计数：一页 20 条逐帖算就是 60 次查询（design D3）。返回的映射覆盖全部入参标识， 未命中的按 {@link PostStats#ZERO} 补齐。
 */
public interface PostStatsQuery {

    Map<Long, PostStats> countByPostIds(Collection<Long> postIds);
}
