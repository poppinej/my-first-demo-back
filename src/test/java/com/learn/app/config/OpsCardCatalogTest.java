package com.learn.app.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.controller.OpsCardDTO;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

/** 验收 homepage-ops-cards：静态配置的过滤、排序、裁剪与空配置处理。 */
class OpsCardCatalogTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private OpsCardCatalog catalogOf(String json) {
        return new OpsCardCatalog(
                new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)), objectMapper);
    }

    private static String card(String id, int sortOrder, String status) {
        return """
            {"id":"%s","title":"%s 标题","imageUrl":"/ops/%s.jpg","linkUrl":"https://example.com/%s","status":"%s","sortOrder":%d}
            """
                .formatted(id, id, id, id, status, sortOrder);
    }

    private static String json(String... cards) {
        return "[" + String.join(",", cards) + "]";
    }

    @Test
    @DisplayName("按 sortOrder 升序返回上架卡片")
    void sortsActiveCardsBySortOrder() {
        OpsCardCatalog catalog =
                catalogOf(
                        json(
                                card("a", 2, "active"),
                                card("b", 1, "active"),
                                card("c", 3, "active")));

        assertThat(catalog.list()).extracting(OpsCardDTO::id).containsExactly("b", "a", "c");
    }

    @Test
    @DisplayName("超过上限时只保留 sortOrder 最靠前的 3 条")
    void trimsToThreeCards() {
        OpsCardCatalog catalog =
                catalogOf(
                        json(
                                card("a", 5, "active"),
                                card("b", 4, "active"),
                                card("c", 3, "active"),
                                card("d", 2, "active"),
                                card("e", 1, "active")));

        assertThat(catalog.list()).extracting(OpsCardDTO::id).containsExactly("e", "d", "c");
    }

    @Test
    @DisplayName("hidden 卡片被过滤，不占用数量配额")
    void filtersHiddenCards() {
        OpsCardCatalog catalog =
                catalogOf(
                        json(
                                card("a", 1, "active"),
                                card("hidden", 0, "hidden"),
                                card("b", 2, "active")));

        assertThat(catalog.list()).extracting(OpsCardDTO::id).containsExactly("a", "b");
    }

    @Test
    @DisplayName("空配置返回空列表")
    void emptyConfigYieldsEmptyList() {
        assertThat(catalogOf("[]").list()).isEmpty();
    }
}
