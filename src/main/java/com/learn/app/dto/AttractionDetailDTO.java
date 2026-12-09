package com.learn.app.dto;

/**
 * 景点详情：详情页所需的完整字段，含 Markdown 正文与实用信息，不含内部主键与运营字段。
 *
 * <p>{@code id} 为景点 slug（对外字符串标识），{@code rating} 为 0.0–5.0，{@code topic} 为主题码。
 */
public record AttractionDetailDTO(
        String id,
        String name,
        String summary,
        String description,
        String imageUrl,
        double rating,
        String citySlug,
        String cityName,
        String topic,
        String address,
        String openingHours,
        String ticketPrice,
        String bookingUrl) {}
