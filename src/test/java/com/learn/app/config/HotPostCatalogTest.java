package com.learn.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.learn.app.controller.PostSummaryDTO;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

/** 验收 homepage-hot-posts：时间窗口、排序、数量与城市/主题过滤。 */
class HotPostCatalogTest {

    /** 固定「当前时间」，让 7 日窗口断言不随真实日期漂移。 */
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-02T00:00:00Z"), ZoneOffset.UTC);

    private final ObjectMapper objectMapper =
            new ObjectMapper().registerModule(new JavaTimeModule());

    private HotPostCatalog catalogOf(String json) {
        return new HotPostCatalog(
                new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)), objectMapper, CLOCK);
    }

    private static String post(
            String id,
            int heatScore,
            String publishedAt,
            String city,
            String topic,
            String source) {
        return """
            {"id":"%s","title":"%s 标题","source":"%s","heatScore":%d,"url":"https://example.com/%s","publishedAt":"%s","city":"%s","topic":"%s"}
            """
                .formatted(id, id, source, heatScore, id, publishedAt, city, topic);
    }

    private static String json(String... posts) {
        return "[" + String.join(",", posts) + "]";
    }

    @Test
    @DisplayName("默认只返回近 7 日窗口内的帖子")
    void excludesPostsOutsideWindow() {
        HotPostCatalog catalog =
                catalogOf(
                        json(
                                post(
                                        "fresh",
                                        100,
                                        "2026-12-01T00:00:00Z",
                                        "beijing",
                                        "food",
                                        "reddit"),
                                post(
                                        "week-old",
                                        100,
                                        "2026-11-26T00:00:00Z",
                                        "beijing",
                                        "food",
                                        "reddit"),
                                post(
                                        "stale",
                                        999,
                                        "2026-11-24T00:00:00Z",
                                        "beijing",
                                        "food",
                                        "reddit")));

        assertThat(catalog.list(7, 5, null, null))
                .extracting(PostSummaryDTO::id)
                .containsExactly("fresh", "week-old");
    }

    @Test
    @DisplayName("热度降序；热度相同时新的在前，再按 id 升序")
    void sortsByHeatThenPublishedAtThenId() {
        HotPostCatalog catalog =
                catalogOf(
                        json(
                                post("b", 100, "2026-12-01T00:00:00Z", "beijing", "food", "reddit"),
                                post("a", 100, "2026-12-01T00:00:00Z", "beijing", "food", "reddit"),
                                post(
                                        "newer",
                                        100,
                                        "2026-12-01T12:00:00Z",
                                        "beijing",
                                        "food",
                                        "reddit"),
                                post(
                                        "cool",
                                        50,
                                        "2026-12-01T12:00:00Z",
                                        "beijing",
                                        "food",
                                        "reddit")));

        assertThat(catalog.list(7, 5, null, null))
                .extracting(PostSummaryDTO::id)
                .containsExactly("newer", "a", "b", "cool");
    }

    @Test
    @DisplayName("超过 limit 时只保留热度最高的条目")
    void trimsToLimit() {
        HotPostCatalog catalog =
                catalogOf(
                        json(
                                post("a", 10, "2026-12-01T00:00:00Z", "beijing", "food", "reddit"),
                                post("b", 50, "2026-12-01T00:00:00Z", "beijing", "food", "reddit"),
                                post("c", 30, "2026-12-01T00:00:00Z", "beijing", "food", "reddit"),
                                post("d", 40, "2026-12-01T00:00:00Z", "beijing", "food", "reddit"),
                                post("e", 20, "2026-12-01T00:00:00Z", "beijing", "food", "reddit"),
                                post(
                                        "f",
                                        60,
                                        "2026-12-01T00:00:00Z",
                                        "beijing",
                                        "food",
                                        "reddit")));

        assertThat(catalog.list(7, 5, null, null))
                .extracting(PostSummaryDTO::id)
                .containsExactly("f", "b", "d", "c", "e");
    }

    @Test
    @DisplayName("按城市与主题过滤，双条件取交集")
    void filtersByCityAndTopic() {
        HotPostCatalog catalog =
                catalogOf(
                        json(
                                post(
                                        "bj-food",
                                        100,
                                        "2026-12-01T00:00:00Z",
                                        "beijing",
                                        "food",
                                        "reddit"),
                                post(
                                        "bj-history",
                                        90,
                                        "2026-12-01T00:00:00Z",
                                        "beijing",
                                        "history",
                                        "reddit"),
                                post(
                                        "cd-food",
                                        80,
                                        "2026-12-01T00:00:00Z",
                                        "chengdu",
                                        "food",
                                        "reddit")));

        assertThat(catalog.list(7, 5, "beijing", null))
                .extracting(PostSummaryDTO::id)
                .containsExactly("bj-food", "bj-history");
        assertThat(catalog.list(7, 5, "beijing", "food"))
                .extracting(PostSummaryDTO::id)
                .containsExactly("bj-food");
        assertThat(catalog.list(7, 5, "shanghai", null)).isEmpty();
    }

    @Test
    @DisplayName("空数据集返回空列表")
    void emptyDatasetYieldsEmptyList() {
        assertThat(catalogOf("[]").list(7, 5, null, null)).isEmpty();
    }

    @Test
    @DisplayName("数据集文件缺失时返回空列表")
    void missingDatasetYieldsEmptyList() {
        HotPostCatalog catalog =
                new HotPostCatalog(new ClassPathResource("not-exists.json"), objectMapper, CLOCK);

        assertThat(catalog.list(7, 5, null, null)).isEmpty();
    }

    @Test
    @DisplayName("来源不在 reddit/youtube 时启动即失败")
    void rejectsUnknownSource() {
        String json = json(post("bad", 10, "2026-12-01T00:00:00Z", "beijing", "food", "weibo"));

        assertThatThrownBy(() -> catalogOf(json))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("source");
    }
}
