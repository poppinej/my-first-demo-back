package com.learn.app.dto;

import java.util.List;

/** 评论列表分页响应；{@code total} 只计可见的顶层评论（含仍有回复的已删除占位）。 */
public record CommentPageResponse(List<CommentResponse> items, int page, int size, long total) {}
