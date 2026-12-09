package com.learn.app.dto;

import java.util.List;

/**
 * 单条评论：顶层评论内联全部未删除回复，回复的 {@code replies} 恒为空列表（只允许两层，design D5）。
 *
 * <p>已删除且仍有回复的顶层评论下发 {@code deleted=true}，且 {@code content} / {@code authorId} / {@code authorName}
 * 全为 {@code null}（design D8）。
 */
public record CommentResponse(
        String id,
        String parentCommentId,
        String authorId,
        String authorName,
        String content,
        String createdAt,
        boolean deleted,
        long replyCount,
        List<CommentResponse> replies) {}
