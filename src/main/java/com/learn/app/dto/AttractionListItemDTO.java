package com.learn.app.dto;

/** 景点列表项：列表页卡片所需字段，含城市展示信息与主题标签，不含正文与内部主键。 */
public record AttractionListItemDTO(
        String id,
        String name,
        String summary,
        String imageUrl,
        double rating,
        String citySlug,
        String cityName,
        String topic,
        String url) {}
