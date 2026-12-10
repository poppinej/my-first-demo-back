package com.learn.app.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 首页景点排行榜缓存配置。
 *
 * <p>默认开启、TTL 5 分钟：默认榜单允许在窗口内返回旧结果（规格见 attractions-catalog），带筛选或自定义条数的请求不经过缓存。 非法 TTL
 * 直接让应用启动失败，而不是在运行期把 0 秒当成「永不过期」。
 *
 * @param enabled 是否装配 Redis 缓存适配器；关闭时走无缓存实现，行为与加缓存前一致
 * @param ttl 缓存有效期，必须为正
 */
@ConfigurationProperties(prefix = "app.ranking-cache")
public record RankingCacheProperties(
        @DefaultValue("true") boolean enabled, @DefaultValue("5m") Duration ttl) {

    public RankingCacheProperties {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("排行榜缓存有效期必须为正数");
        }
    }
}
