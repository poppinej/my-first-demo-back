package com.learn.app.dto;

import java.util.List;

/** 景点分页响应：`page`/`size` 回显请求值，`total` 只计满足过滤条件的已发布景点数。 */
public record AttractionPageResponse(
        List<AttractionListItemDTO> items, int page, int size, long total, boolean hasMore) {}
