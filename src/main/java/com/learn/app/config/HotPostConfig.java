package com.learn.app.config;

import java.time.Instant;

/**
 * 热门帖子数据集条目：仅内部使用，不直接下发。
 *
 * <p>`publishedAt` 参与近 N 日窗口过滤，`city` / `topic` 参与筛选，三者都不出现在响应中。
 */
public record HotPostConfig(
        String id,
        String title,
        String source,
        int heatScore,
        String url,
        Instant publishedAt,
        String city,
        String topic) {}
