package com.learn.app.dto;

import java.util.List;

/**
 * 公开列表项，键集合恰为 6 项。
 *
 * <p>不含 {@code content}：列表页只需要卡片信息，正文留给详情端点（见 spec「列表项不含正文」）。
 */
public record PostListItemResponse(
        String id,
        String title,
        String coverImage,
        List<String> tags,
        String authorId,
        String publishedAt) {}
