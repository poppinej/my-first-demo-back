package com.learn.app.dto;

import java.util.List;

/** 公开列表分页响应，键集合恰为 4 项；{@code total} 只计满足筛选条件的已发布帖子数。 */
public record PostPageResponse(List<PostListItemResponse> items, int page, int size, long total) {}
