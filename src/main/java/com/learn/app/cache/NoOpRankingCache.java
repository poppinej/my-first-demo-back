package com.learn.app.cache;

import com.learn.app.controller.AttractionSummaryDTO;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 缓存关闭时的实现：永远未命中，写入直接丢弃。
 *
 * <p>测试环境与 `app.ranking-cache.enabled=false` 时装配，行为与加缓存前完全一致，也是关闭开关后的回滚路径。
 */
@Component
@ConditionalOnProperty(prefix = "app.ranking-cache", name = "enabled", havingValue = "false")
public class NoOpRankingCache implements RankingCache {

    @Override
    public Optional<List<AttractionSummaryDTO>> get(String key) {
        return Optional.empty();
    }

    @Override
    public void put(String key, List<AttractionSummaryDTO> value) {
        // 无缓存实现：丢弃回写。
    }
}
