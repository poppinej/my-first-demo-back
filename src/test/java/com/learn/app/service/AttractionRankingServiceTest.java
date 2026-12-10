package com.learn.app.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.controller.AttractionSummaryDTO;
import com.learn.app.dto.AttractionDetailDTO;
import com.learn.app.repository.AttractionPage;
import com.learn.app.repository.AttractionStore;
import com.learn.app.support.FakeRankingCache;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 attractions-catalog：默认榜单命中/回写缓存，带筛选或自定义条数的请求绕过缓存。 */
class AttractionRankingServiceTest {

    private static final String KEY = "spot:ranking:default";

    private FakeRankingCache cache;
    private RecordingAttractionStore store;
    private AttractionRankingService service;

    @BeforeEach
    void setUp() {
        cache = new FakeRankingCache();
        store = new RecordingAttractionStore(List.of(summary("forbidden-city-palace")));
        service = new AttractionRankingService(store, cache);
    }

    @Test
    @DisplayName("默认路径未命中时回源数据库并回写缓存")
    void defaultPathMissFallsBackToStoreAndWritesCache() {
        List<AttractionSummaryDTO> result = service.list(8, null, null);

        assertThat(result).isEqualTo(store.rows());
        assertThat(store.calls()).isEqualTo(1);
        assertThat(cache.readCount()).isEqualTo(1);
        assertThat(cache.writeCount()).isEqualTo(1);
        assertThat(cache.writtenKeys()).containsExactly(KEY);
    }

    @Test
    @DisplayName("默认路径命中时不再访问数据库")
    void defaultPathHitSkipsStore() {
        List<AttractionSummaryDTO> cached = List.of(summary("cached-attraction"));
        cache.preload(KEY, cached);

        List<AttractionSummaryDTO> result = service.list(8, null, null);

        assertThat(result).isEqualTo(cached);
        assertThat(store.calls()).isZero();
    }

    @Test
    @DisplayName("缓存里的空数组也算命中且不回源")
    void emptyCachedResultStillHits() {
        cache.preload(KEY, List.of());

        List<AttractionSummaryDTO> result = service.list(8, null, null);

        assertThat(result).isEmpty();
        assertThat(store.calls()).isZero();
    }

    @Test
    @DisplayName("按城市筛选的请求既不读也不写缓存")
    void cityFilterBypassesCache() {
        assertThat(service.list(8, "beijing", null)).isEqualTo(store.rows());
        assertBypassedCache();
    }

    @Test
    @DisplayName("按主题筛选的请求既不读也不写缓存")
    void topicFilterBypassesCache() {
        assertThat(service.list(8, null, "history")).isEqualTo(store.rows());
        assertBypassedCache();
    }

    @Test
    @DisplayName("自定义条数的请求既不读也不写缓存")
    void customLimitBypassesCache() {
        assertThat(service.list(5, null, null)).isEqualTo(store.rows());
        assertBypassedCache();
    }

    @Test
    @DisplayName("带筛选且 limit 为 8 的请求仍然绕过缓存")
    void filteredRequestWithDefaultLimitBypassesCache() {
        assertThat(service.list(8, "beijing", null)).isEqualTo(store.rows());
        assertThat(store.calls()).isEqualTo(1);
        assertThat(cache.readCount()).isZero();
        assertThat(cache.writeCount()).isZero();
    }

    private void assertBypassedCache() {
        assertThat(store.calls()).isEqualTo(1);
        assertThat(cache.readCount()).isZero();
        assertThat(cache.writeCount()).isZero();
    }

    private static AttractionSummaryDTO summary(String id) {
        return new AttractionSummaryDTO(
                id, "故宫博物院", "/attractions/attraction-1.jpg", 4.9, "/booking");
    }

    /** 记录调用次数的最小替身：分页与详情不经排行榜服务，一旦被调用即视为用例设计错误。 */
    private static final class RecordingAttractionStore implements AttractionStore {

        private final List<AttractionSummaryDTO> rows;
        private int calls;

        private RecordingAttractionStore(List<AttractionSummaryDTO> rows) {
            this.rows = rows;
        }

        @Override
        public List<AttractionSummaryDTO> list(int limit, String citySlug, String topic) {
            calls++;
            return rows;
        }

        @Override
        public AttractionPage listPage(int page, int size, String citySlug, String topic) {
            throw new UnsupportedOperationException("分页列表不经排行榜服务");
        }

        @Override
        public Optional<AttractionDetailDTO> findDetail(String slug) {
            throw new UnsupportedOperationException("详情不经排行榜服务");
        }

        private List<AttractionSummaryDTO> rows() {
            return rows;
        }

        private int calls() {
            return calls;
        }
    }
}
