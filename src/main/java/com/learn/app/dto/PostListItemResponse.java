package com.learn.app.dto;

import java.util.List;

/**
 * 公开列表项，键集合恰为 9 项。
 *
 * <p>不含 {@code content}：列表页只需要卡片信息，正文留给详情端点（见 spec「列表项不含正文」）。
 *
 * <p>三项计数与 {@code /interactions} 快照同名同义：{@code commentCount} 只计未软删除的评论（含回复）， {@code upCount} /
 * {@code collectCount} 与互动快照一致（design D1 / D2）。
 */
public record PostListItemResponse(
        String id,
        String title,
        String coverImage,
        List<String> tags,
        String authorId,
        String publishedAt,
        long commentCount,
        long upCount,
        long collectCount) {}
