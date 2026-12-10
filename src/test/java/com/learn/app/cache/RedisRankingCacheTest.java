package com.learn.app.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.config.RankingCacheProperties;
import com.learn.app.controller.AttractionSummaryDTO;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/** 验收 attractions-catalog：Redis 适配器的 TTL、序列化与「缓存不可用降级」三条行为。 */
class RedisRankingCacheTest {

    private static final String KEY = "spot:ranking:default";
    private static final Duration TTL = Duration.ofMinutes(5);

    private ValueOperations<String, String> ops;
    private ObjectMapper objectMapper;
    private RedisRankingCache cache;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        objectMapper = new ObjectMapper();
        cache = new RedisRankingCache(redis, objectMapper, new RankingCacheProperties(true, TTL));
    }

    @Test
    @DisplayName("写缓存传入配置的 TTL 并序列化为 JSON")
    void putWritesJsonWithConfiguredTtl() {
        cache.put(KEY, List.of(summary()));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(ops).set(eq(KEY), payload.capture(), eq(TTL));
        assertThat(payload.getValue()).contains("\"forbidden-city-palace\"").contains("故宫博物院");
    }

    @Test
    @DisplayName("命中时反序列化为景点摘要列表")
    void getReturnsDeserializedValue() throws Exception {
        when(ops.get(KEY)).thenReturn(objectMapper.writeValueAsString(List.of(summary())));

        Optional<List<AttractionSummaryDTO>> result = cache.get(KEY);

        assertThat(result).isPresent();
        assertThat(result.get()).containsExactly(summary());
    }

    @Test
    @DisplayName("未命中返回空")
    void getMissReturnsEmpty() {
        when(ops.get(KEY)).thenReturn(null);

        assertThat(cache.get(KEY)).isEmpty();
    }

    @Test
    @DisplayName("连接不可用时读按未命中，写不抛异常")
    void connectionFailureDegrades() {
        when(ops.get(KEY)).thenThrow(new RedisConnectionFailureException("redis down"));
        doThrow(new RedisConnectionFailureException("redis down"))
                .when(ops)
                .set(anyString(), anyString(), any(Duration.class));

        assertThat(cache.get(KEY)).isEmpty();
        assertThatCode(() -> cache.put(KEY, List.of(summary()))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("存量值不是合法 JSON 时读按未命中")
    void malformedPayloadDegrades() {
        when(ops.get(KEY)).thenReturn("not-json");

        assertThat(cache.get(KEY)).isEmpty();
    }

    private static AttractionSummaryDTO summary() {
        return new AttractionSummaryDTO(
                "forbidden-city-palace", "故宫博物院", "/attractions/attraction-1.jpg", 4.9, "/booking");
    }
}
