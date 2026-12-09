package com.learn.app.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 分页响应，键集合恰为 6 项；{@code total} 只计满足筛选条件的已发布帖子数。
 *
 * <p>公开列表与「我的收藏」共用同一形状：{@code nextCursor} 在 {@code sort=latest}、本页非空且 {@code hasMore}
 * 时由末条编码（未带游标的首页同样返回）；计数排序与收藏列表恒为 {@code null}（design D7）。
 */
public record PostPageResponse(
        List<PostListItemResponse> items,
        int page,
        int size,
        long total,
        @Schema(types = {"string", "null"}) String nextCursor,
        boolean hasMore) {}
