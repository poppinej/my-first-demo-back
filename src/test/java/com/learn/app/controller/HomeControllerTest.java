package com.learn.app.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/** 验收 homepage-ops-cards：端点契约、内部字段不下发与配置驱动的输出。 */
@SpringBootTest
@AutoConfigureMockMvc
class HomeControllerTest {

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
}
