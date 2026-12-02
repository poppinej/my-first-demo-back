package com.learn.app.config;

/**
 * 热门景点数据集条目：仅内部使用，不直接下发。
 *
 * <p>`city` / `topic` 参与筛选，不出现在响应中。
 */
public record AttractionConfig(
        String id,
        String name,
        String imageUrl,
        double rating,
        String url,
        String city,
        String topic) {}
