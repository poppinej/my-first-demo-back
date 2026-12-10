package com.learn.app.service;

import com.learn.app.cache.RankingCache;
import com.learn.app.controller.AttractionSummaryDTO;
import com.learn.app.repository.AttractionStore;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 首页热门景点排行榜：默认榜单走缓存，其余请求直读数据库。
 *
 * <p>只有「无城市、无主题、条数等于首页默认值」的请求读写缓存；带筛选或自定义条数的结果多样性高、命中率低， 直查数据库保证它们在数据变更后的下一次请求即反映变化（规格见
 * attractions-catalog）。
 *
 * <p>缓存故障不影响响应：{@link RankingCache} 的实现把读写异常折算成「未命中」，本类不做异常处理。
 */
@Service
public class AttractionRankingService {

    /** 首页默认榜单的缓存键：单一 key，避免按筛选组合涨出上千个键。 */
    static final String RANKING_CACHE_KEY = "spot:ranking:default";

    /** 首页默认条数，与 GET /api/home/attractions 的 limit 默认值保持一致。 */
    private static final int DEFAULT_LIMIT = 8;

    private final AttractionStore attractionStore;
    private final RankingCache rankingCache;

    public AttractionRankingService(AttractionStore attractionStore, RankingCache rankingCache) {
        this.attractionStore = attractionStore;
        this.rankingCache = rankingCache;
    }

    /** 首页热门景点：默认榜单优先读缓存，未命中时回源数据库并回写。 */
    public List<AttractionSummaryDTO> list(int limit, String city, String topic) {
        if (!cacheable(limit, city, topic)) {
            return attractionStore.list(limit, city, topic);
        }

        return rankingCache
                .get(RANKING_CACHE_KEY)
                .orElseGet(
                        () -> {
                            List<AttractionSummaryDTO> rows =
                                    attractionStore.list(limit, city, topic);
                            rankingCache.put(RANKING_CACHE_KEY, rows);
                            return rows;
                        });
    }

    /** 命中缓存的唯一条件：无城市、无主题、条数等于首页默认值。 */
    private static boolean cacheable(int limit, String city, String topic) {
        return city == null && topic == null && limit == DEFAULT_LIMIT;
    }
}
