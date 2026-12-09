package com.learn.app.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** 验收首页数据端点：运营卡片、热门帖子与热门景点契约。 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.hot-posts.location=classpath:hot-posts-test.json")
class HomeControllerTest {

    /** 固定当前时间，保证近 7 日窗口断言稳定。 */
    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2026-12-02T00:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("GET /api/home/ops-cards 返回统一响应体与 3 张上架卡片")
    void listsActiveOpsCards() throws Exception {
        mockMvc.perform(get("/api/home/ops-cards"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data", hasSize(3)))
                .andExpect(jsonPath("$.data[0].id").value("spring-outing"))
                .andExpect(jsonPath("$.data[0].title").isNotEmpty())
                .andExpect(jsonPath("$.data[0].imageUrl").value("/ops/ops-card-spring.jpg"))
                .andExpect(jsonPath("$.data[0].linkUrl").isNotEmpty())
                .andExpect(jsonPath("$.data[0].*", hasSize(4)))
                .andExpect(jsonPath("$.data[0].status").doesNotExist())
                .andExpect(jsonPath("$.data[0].sortOrder").doesNotExist())
                .andExpect(jsonPath("$.data[?(@.id == 'winter-promo')]").isEmpty());
    }

    @Test
    @DisplayName("GET /api/home/hot-posts 默认返回近 7 日热度 TOP5，内部字段不下发")
    void listsDefaultHotPosts() throws Exception {
        mockMvc.perform(get("/api/home/hot-posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data", hasSize(5)))
                .andExpect(jsonPath("$.data[0].id").value("p1"))
                .andExpect(jsonPath("$.data[0].source").value("reddit"))
                .andExpect(jsonPath("$.data[0].heatScore").value(100))
                .andExpect(jsonPath("$.data[0].*", hasSize(5)))
                .andExpect(jsonPath("$.data[0].publishedAt").doesNotExist())
                .andExpect(jsonPath("$.data[0].city").doesNotExist())
                .andExpect(jsonPath("$.data[0].topic").doesNotExist())
                .andExpect(jsonPath("$.data[4].id").value("p5"))
                .andExpect(jsonPath("$.data[?(@.id == 'p6-expired')]").isEmpty());
    }

    @Test
    @DisplayName("GET /api/home/hot-posts 按城市过滤，无匹配返回空数组")
    void filtersHotPostsByCity() throws Exception {
        mockMvc.perform(get("/api/home/hot-posts").param("city", "chengdu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value("p2"));

        mockMvc.perform(get("/api/home/hot-posts").param("city", "atlantis"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    @DisplayName("GET /api/home/hot-posts 参数越界返回 400 与 40000")
    void rejectsOutOfRangeHotPostParams() throws Exception {
        mockMvc.perform(get("/api/home/hot-posts").param("limit", "999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("limit")))
                .andExpect(jsonPath("$.data.fields", hasSize(1)));

        mockMvc.perform(get("/api/home/hot-posts").param("days", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("days")));
    }

    @Test
    @DisplayName("GET /api/home/hot-posts 非 kebab-case 城市返回 400")
    void rejectsInvalidCityPattern() throws Exception {
        mockMvc.perform(get("/api/home/hot-posts").param("city", "Not_A_City"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("city")));
    }

    @Test
    @DisplayName("GET /api/home/attractions 默认返回种子数据评分 TOP8，内部字段不下发")
    void listsDefaultAttractions() throws Exception {
        mockMvc.perform(get("/api/home/attractions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data", hasSize(8)))
                .andExpect(jsonPath("$.data[0].id").value("forbidden-city-palace"))
                .andExpect(jsonPath("$.data[0].name").value("故宫博物院"))
                .andExpect(jsonPath("$.data[0].imageUrl").value("/attractions/attraction-1.jpg"))
                .andExpect(jsonPath("$.data[0].rating").value(4.9))
                .andExpect(jsonPath("$.data[0].url").isNotEmpty())
                .andExpect(jsonPath("$.data[0].*", hasSize(5)))
                .andExpect(jsonPath("$.data[0].city").doesNotExist())
                .andExpect(jsonPath("$.data[0].topic").doesNotExist())
                .andExpect(jsonPath("$.data[7].id").value("nanluoguxiang-hutong"));
    }

    @Test
    @DisplayName("GET /api/home/attractions 按城市过滤，数据不足返回实际条数")
    void filtersAttractionsByCity() throws Exception {
        mockMvc.perform(get("/api/home/attractions").param("city", "chengdu"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].id").value("chengdu-panda-base"))
                .andExpect(jsonPath("$.data[1].id").value("chengdu-hotpot-street"));

        mockMvc.perform(get("/api/home/attractions").param("city", "atlantis"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    @DisplayName("GET /api/home/attractions 按主题过滤，未知主题返回空数组")
    void filtersAttractionsByTopic() throws Exception {
        mockMvc.perform(get("/api/home/attractions").param("topic", "food"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value("chengdu-hotpot-street"));

        mockMvc.perform(get("/api/home/attractions").param("topic", "shopping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    @DisplayName("GET /api/home/attractions 参数越界返回 400 与 40000")
    void rejectsOutOfRangeAttractionLimit() throws Exception {
        mockMvc.perform(get("/api/home/attractions").param("limit", "999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("limit")))
                .andExpect(jsonPath("$.data.fields", hasSize(1)));
    }

    @Test
    @DisplayName("GET /api/home/attractions 非 kebab-case 城市返回 400")
    void rejectsInvalidAttractionCityPattern() throws Exception {
        mockMvc.perform(get("/api/home/attractions").param("city", "Not_A_City"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000))
                .andExpect(jsonPath("$.data.fields[0].field", containsString("city")));
    }
}
