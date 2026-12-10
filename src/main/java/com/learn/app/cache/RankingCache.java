package com.learn.app.cache;

import com.learn.app.controller.AttractionSummaryDTO;
import java.util.List;
import java.util.Optional;

/**
 * 首页排行榜的缓存端口：只服务「默认榜单」这一个读扩展点（无筛选、默认条数）。
 *
 * <p>实现必须自己承担后端存储的故障，对调用方只暴露两种结果：命中或未命中；读写失败按未命中处理，不得抛出。 带筛选或自定义条数的请求由 {@code
 * AttractionRankingService} 直接读库，不经过本端口。
 */
public interface RankingCache {

    /** 读取缓存；未命中或后端不可用时返回空。 */
    Optional<List<AttractionSummaryDTO>> get(String key);

    /** 写入缓存，过期时间由实现管理；失败不得抛出。 */
    void put(String key, List<AttractionSummaryDTO> value);
}
