package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.learn.app.support.FakeRankingCache;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;

/** 验收 attractions-catalog：默认排行榜经缓存端口取数，筛选请求绕过缓存。 */
@SpringBootTest
@AutoConfigureMockMvc
class HomeRankingCacheIntegrationTest {

    /** 用内存替身顶替 NoOp 实现，使缓存命中/回写对 HTTP 层可观察。 */
    @TestConfiguration
    static class FakeCacheConfig {

        @Bean
        @Primary
        FakeRankingCache fakeRankingCache() {
            return new FakeRankingCache();
        }
    }

    @Autowired private MockMvc mockMvc;

    @Autowired private FakeRankingCache rankingCache;

    @Test
    @DisplayName("连续两次请求默认排行榜：一次回写、两次读缓存，响应完全一致")
    void defaultRankingReadsCacheOnEveryRequest() throws Exception {
        String first = getBody();
        String second = getBody();

        assertThat(second).isEqualTo(first);
        assertThat(rankingCache.readCount()).isEqualTo(2);
        assertThat(rankingCache.writeCount()).isEqualTo(1);
        assertThat(rankingCache.writtenKeys()).containsExactly("spot:ranking:default");
    }

    @Test
    @DisplayName("带城市筛选的请求不碰缓存")
    void cityFilterBypassesCache() throws Exception {
        mockMvc.perform(get("/api/home/attractions").param("city", "chengdu"))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(rankingCache.readCount()).isZero();
        assertThat(rankingCache.writeCount()).isZero();
    }

    private String getBody() throws Exception {
        return mockMvc.perform(get("/api/home/attractions"))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }
}
