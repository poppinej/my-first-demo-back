package com.learn.app.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 验收 attractions-api：景点分页列表、详情与城市选项端点契约。
 *
 * <p>测试库在每个 {@code @SpringBootTest} 类开始前由 {@code support/DatabaseReset} 重建并执行全部迁移，种子数据（5 城市 + 10
 * 景点）为断言基线； 测试专用城市与景点行使用 ID 段 900–999，用例前后清理，不触碰种子。
 */
@SpringBootTest
@AutoConfigureMockMvc
class AttractionControllerTest {

    @Autowired private MockMvc mockMvc;

    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void removeTestRows() {
        jdbc.update("DELETE FROM attractions WHERE id BETWEEN 900 AND 999");
        jdbc.update("DELETE FROM cities WHERE id BETWEEN 900 AND 999");
    }

    @Test
    @DisplayName("GET /api/attractions 默认分页返回种子数据，键集合恰为 9 字段")
    void listsDefaultPage() throws Exception {
        mockMvc.perform(get("/api/attractions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.*", hasSize(5)))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.total").value(10))
                .andExpect(jsonPath("$.data.hasMore").value(false))
                .andExpect(jsonPath("$.data.items", hasSize(10)))
                .andExpect(jsonPath("$.data.items[0].id").value("forbidden-city-palace"))
                .andExpect(jsonPath("$.data.items[0].name").value("故宫博物院"))
                .andExpect(jsonPath("$.data.items[0].summary").isNotEmpty())
                .andExpect(
                        jsonPath("$.data.items[0].imageUrl").value("/attractions/attraction-1.jpg"))
                .andExpect(jsonPath("$.data.items[0].rating").value(4.9))
                .andExpect(jsonPath("$.data.items[0].citySlug").value("beijing"))
                .andExpect(jsonPath("$.data.items[0].cityName").value("北京"))
                .andExpect(jsonPath("$.data.items[0].topic").value("history"))
                .andExpect(jsonPath("$.data.items[0].url").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].*", hasSize(9)));
    }

    @Test
    @DisplayName("GET /api/attractions 第二页切片正确，末页 hasMore=false")
    void slicesSecondPage() throws Exception {
        mockMvc.perform(get("/api/attractions").param("page", "2").param("size", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.size").value(4))
                .andExpect(jsonPath("$.data.items", hasSize(4)))
                .andExpect(jsonPath("$.data.items[0].id").value("bund-night-walk"))
                .andExpect(jsonPath("$.data.hasMore").value(true));

        mockMvc.perform(get("/api/attractions").param("page", "3").param("size", "4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    @DisplayName("GET /api/attractions 超出末页返回空 items 与真实 total")
    void returnsEmptyPageBeyondEnd() throws Exception {
        mockMvc.perform(get("/api/attractions").param("page", "99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items", hasSize(0)))
                .andExpect(jsonPath("$.data.total").value(10))
                .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    @DisplayName("GET /api/attractions 分页参数越界返回 400 与字段错误")
    void rejectsOutOfRangePaging() throws Exception {
        mockMvc.perform(get("/api/attractions").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("page")));

        mockMvc.perform(get("/api/attractions").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("size")));

        mockMvc.perform(get("/api/attractions").param("size", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("size")));
    }

    @Test
    @DisplayName("GET /api/attractions 非 kebab-case 城市返回 400")
    void rejectsInvalidCityPattern() throws Exception {
        mockMvc.perform(get("/api/attractions").param("city", "Not_A_City"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("city")));
    }

    @Test
    @DisplayName("GET /api/attractions 非 kebab-case 主题返回 400")
    void rejectsInvalidTopicPattern() throws Exception {
        mockMvc.perform(get("/api/attractions").param("topic", "Not_A_Topic"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("topic")));
    }

    @Test
    @DisplayName("GET /api/attractions size=50 为合法上界")
    void acceptsSizeAtUpperBound() throws Exception {
        mockMvc.perform(get("/api/attractions").param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.size").value(50))
                .andExpect(jsonPath("$.data.items", hasSize(10)))
                .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    @DisplayName("GET /api/attractions 城市与主题双条件取交集")
    void filtersByCityAndTopic() throws Exception {
        mockMvc.perform(get("/api/attractions").param("city", "beijing").param("topic", "history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].id").value("forbidden-city-palace"))
                .andExpect(jsonPath("$.data.items[1].id").value("great-wall-mutianyu"));
    }

    @Test
    @DisplayName("GET /api/attractions 未知城市返回空页")
    void returnsEmptyForUnknownCity() throws Exception {
        mockMvc.perform(get("/api/attractions").param("city", "atlantis"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items", hasSize(0)))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.hasMore").value(false));
    }

    @Test
    @DisplayName("GET /api/attractions/{slug} 返回种子景点详情，键集合恰为 13 字段")
    void returnsAttractionDetail() throws Exception {
        mockMvc.perform(get("/api/attractions/forbidden-city-palace"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.id").value("forbidden-city-palace"))
                .andExpect(jsonPath("$.data.name").value("故宫博物院"))
                .andExpect(jsonPath("$.data.summary").isNotEmpty())
                .andExpect(jsonPath("$.data.description", containsString("## 亮点")))
                .andExpect(jsonPath("$.data.imageUrl").value("/attractions/attraction-1.jpg"))
                .andExpect(jsonPath("$.data.rating").value(4.9))
                .andExpect(jsonPath("$.data.citySlug").value("beijing"))
                .andExpect(jsonPath("$.data.cityName").value("北京"))
                .andExpect(jsonPath("$.data.topic").value("history"))
                .andExpect(jsonPath("$.data.address").value("北京市东城区景山前街4号"))
                .andExpect(jsonPath("$.data.openingHours").value("08:30-17:00（周一闭馆）"))
                .andExpect(jsonPath("$.data.ticketPrice").value("60 元（旺季）"))
                .andExpect(jsonPath("$.data.bookingUrl", containsString("forbidden-city-palace")))
                .andExpect(jsonPath("$.data.*", hasSize(13)));
    }

    @Test
    @DisplayName("GET /api/attractions/{slug} draft、软删与城市软删均返回 404 且不带景点数据")
    void returnsNotFoundForInvisibleAttraction() throws Exception {
        insertAttraction(910, "draft-hideout", 1, "draft", null);
        insertAttraction(911, "deleted-hideout", 1, "published", Instant.now());
        jdbc.update(
                "INSERT INTO cities (id, slug, name, status, deleted_at) VALUES (902, 'sunken-city', '沉没之城', 'active', CURRENT_TIMESTAMP(3))");
        insertAttraction(912, "city-hidden", 902, "published", null);

        for (String slug : List.of("draft-hideout", "deleted-hideout", "city-hidden")) {
            mockMvc.perform(get("/api/attractions/" + slug))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value(40400))
                    .andExpect(jsonPath("$.message").isNotEmpty())
                    .andExpect(jsonPath("$.data").doesNotExist());
        }
    }

    @Test
    @DisplayName("GET /api/attractions/{slug} 库中不存在的 slug 返回 404 与 40400")
    void returnsNotFoundForUnknownSlug() throws Exception {
        mockMvc.perform(get("/api/attractions/atlantis-palace"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40400));
    }

    @Test
    @DisplayName("GET /api/attractions/{slug} 非 kebab-case 标识返回 400 与字段错误")
    void rejectsInvalidSlugPattern() throws Exception {
        mockMvc.perform(get("/api/attractions/Not_A_Slug"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("slug")));
    }

    @Test
    @DisplayName("GET /api/cities 返回 5 个启用城市，顺序为种子顺序，键集合恰为 slug+name")
    void listsCityOptions() throws Exception {
        mockMvc.perform(get("/api/cities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data", hasSize(5)))
                .andExpect(jsonPath("$.data[0].slug").value("beijing"))
                .andExpect(jsonPath("$.data[0].name").value("北京"))
                .andExpect(jsonPath("$.data[0].*", hasSize(2)))
                .andExpect(jsonPath("$.data[1].slug").value("shanghai"))
                .andExpect(jsonPath("$.data[2].slug").value("chengdu"))
                .andExpect(jsonPath("$.data[3].slug").value("xian"))
                .andExpect(jsonPath("$.data[4].slug").value("hangzhou"));
    }

    @Test
    @DisplayName("GET /api/cities 不包含 disabled 城市")
    void excludesDisabledCities() throws Exception {
        jdbc.update(
                "INSERT INTO cities (id, slug, name, status) VALUES (901, 'testpolis', '测试城', 'disabled')");

        mockMvc.perform(get("/api/cities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(5)))
                .andExpect(jsonPath("$.data[?(@.slug == 'testpolis')]").isEmpty());
    }

    /** 插入详情可见性用例的测试行；ID 段 900–999 由 removeTestRows 清理。 */
    private void insertAttraction(
            long id, String slug, long cityId, String status, Instant deletedAt) {
        jdbc.update(
                """
                INSERT INTO attractions
                    (id, slug, name, name_en, summary, description, cover_image_url, city_id,
                     topic, rating, address, opening_hours, ticket_price, booking_url, status,
                     featured_rank, deleted_at)
                VALUES (?, ?, ?, NULL, ?, ?, ?, ?, 'history', 4.5, ?, ?, ?, ?, ?, 0, ?)
                """,
                id,
                slug,
                slug + "名称",
                slug + "摘要",
                slug + "正文",
                "/attractions/attraction-1.jpg",
                cityId,
                "测试地址",
                "09:00-18:00",
                "免费",
                "https://example.com/attractions/" + slug,
                status,
                deletedAt == null ? null : Timestamp.from(deletedAt));
    }
}
