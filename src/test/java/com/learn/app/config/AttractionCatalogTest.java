package com.learn.app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.controller.AttractionSummaryDTO;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

/** 验收 homepage-top-attractions：评分排序、数量裁剪与城市/主题过滤。 */
class AttractionCatalogTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private AttractionCatalog catalogOf(String json) {
        return new AttractionCatalog(
                new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)), objectMapper);
    }

    private static String attraction(String id, double rating, String city, String topic) {
        return """
            {"id":"%s","name":"%s 景点","imageUrl":"/attractions/%s.jpg","rating":%s,"url":"https://example.com/%s","city":"%s","topic":"%s"}
            """
                .formatted(id, id, id, rating, id, city, topic);
    }

    private static String json(String... attractions) {
        return "[" + String.join(",", attractions) + "]";
    }

    @Test
    @DisplayName("评分降序；评分相同时按 id 升序")
    void sortsByRatingThenId() {
        AttractionCatalog catalog =
                catalogOf(
                        json(
                                attraction("b", 4.7, "beijing", "history"),
                                attraction("a", 4.7, "beijing", "history"),
                                attraction("top", 4.9, "shanghai", "city-walk"),
                                attraction("low", 4.1, "chengdu", "food")));

        assertThat(catalog.list(8, null, null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("top", "a", "b", "low");
    }

    @Test
    @DisplayName("超过 limit 时只保留评分最高的条目")
    void trimsToLimit() {
        AttractionCatalog catalog =
                catalogOf(
                        json(
                                attraction("a", 4.2, "beijing", "history"),
                                attraction("b", 4.9, "beijing", "history"),
                                attraction("c", 4.5, "beijing", "history"),
                                attraction("d", 4.8, "beijing", "history")));

        assertThat(catalog.list(2, null, null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("b", "d");
    }

    @Test
    @DisplayName("数据不足 limit 时返回实际条数")
    void returnsFewerThanLimit() {
        AttractionCatalog catalog =
                catalogOf(
                        json(
                                attraction("a", 4.9, "beijing", "history"),
                                attraction("b", 4.6, "beijing", "history"),
                                attraction("c", 4.3, "beijing", "history")));

        assertThat(catalog.list(8, null, null)).hasSize(3);
    }

    @Test
    @DisplayName("按城市与主题过滤，双条件取交集；无匹配返回空列表")
    void filtersByCityAndTopic() {
        AttractionCatalog catalog =
                catalogOf(
                        json(
                                attraction("bj-history", 4.9, "beijing", "history"),
                                attraction("bj-food", 4.8, "beijing", "food"),
                                attraction("cd-food", 4.7, "chengdu", "food")));

        assertThat(catalog.list(8, "beijing", null))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("bj-history", "bj-food");
        assertThat(catalog.list(8, "beijing", "food"))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("bj-food");
        assertThat(catalog.list(8, "hangzhou", null)).isEmpty();
    }

    @Test
    @DisplayName("筛选值大小写与空白会被归一化")
    void normalizesFilterValues() {
        AttractionCatalog catalog = catalogOf(json(attraction("cd-food", 4.7, "chengdu", "food")));

        assertThat(catalog.list(8, "  Chengdu ", " FOOD"))
                .extracting(AttractionSummaryDTO::id)
                .containsExactly("cd-food");
    }

    @Test
    @DisplayName("摘要只包含展示字段，并保留评分精度")
    void mapsSummaryFieldsOnly() {
        AttractionCatalog catalog = catalogOf(json(attraction("cd-food", 4.75, "chengdu", "food")));

        AttractionSummaryDTO summary = catalog.list(8, null, null).get(0);

        assertThat(summary.id()).isEqualTo("cd-food");
        assertThat(summary.name()).isEqualTo("cd-food 景点");
        assertThat(summary.imageUrl()).isEqualTo("/attractions/cd-food.jpg");
        assertThat(summary.rating()).isCloseTo(4.75, within(0.001));
        assertThat(summary.url()).isEqualTo("https://example.com/cd-food");
    }

    @Test
    @DisplayName("空数据集返回空列表")
    void emptyDatasetYieldsEmptyList() {
        assertThat(catalogOf("[]").list(8, null, null)).isEmpty();
    }

    @Test
    @DisplayName("数据集文件缺失时返回空列表")
    void missingDatasetYieldsEmptyList() {
        AttractionCatalog catalog =
                new AttractionCatalog(new ClassPathResource("not-exists.json"), objectMapper);

        assertThat(catalog.list(8, null, null)).isEmpty();
    }
}
