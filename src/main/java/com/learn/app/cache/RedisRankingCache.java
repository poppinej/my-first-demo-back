package com.learn.app.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.config.RankingCacheProperties;
import com.learn.app.controller.AttractionSummaryDTO;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 排行榜缓存的 Redis 实现：JSON 数组 + Redis 服务端过期，不引入应用侧过期判断（因此不需要注入 {@link java.time.Clock}）。
 *
 * <p>失败语义是 fail-open：连接不可用、超时或存量值损坏都记为 warn 并按未命中处理；加缓存不允许把端点的可用性拉低到 「Redis 与 MySQL 同时可用」。
 */
@Component
@ConditionalOnProperty(
        prefix = "app.ranking-cache",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class RedisRankingCache implements RankingCache {

    private static final Logger log = LoggerFactory.getLogger(RedisRankingCache.class);

    private static final TypeReference<List<AttractionSummaryDTO>> VALUE_TYPE =
            new TypeReference<>() {};

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final RankingCacheProperties properties;

    public RedisRankingCache(
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            RankingCacheProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Override
    public Optional<List<AttractionSummaryDTO>> get(String key) {
        try {
            String payload = redis.opsForValue().get(key);
            if (payload == null) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(payload, VALUE_TYPE));
        } catch (RuntimeException | JsonProcessingException e) {
            log.warn("排行榜缓存读取失败，按未命中回源数据库：{}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public void put(String key, List<AttractionSummaryDTO> value) {
        try {
            String payload = objectMapper.writeValueAsString(value);
            redis.opsForValue().set(key, payload, properties.ttl());
        } catch (RuntimeException | JsonProcessingException e) {
            log.warn("排行榜缓存写入失败，忽略本次回写：{}", e.getClass().getSimpleName());
        }
    }
}
