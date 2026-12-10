package com.learn.app.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 注册排行榜缓存配置；具体实现按 {@code app.ranking-cache.enabled} 二选一装配（见 cache 包）。 */
@Configuration
@EnableConfigurationProperties(RankingCacheProperties.class)
public class RankingCacheConfig {}
