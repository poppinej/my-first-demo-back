package com.learn.app.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 通知条目，键集合恰为十一项（design D3）。
 *
 * <p>扁平而非 PRD 草案的 {@code actor} / {@code target} 嵌套：与 {@code CommentResponse}、{@code
 * PostListItemResponse} 的既有形状一致。四个标识对外一律字符串；{@code commentId} 仅 {@code comment_reply} 有值。
 */
public record NotificationResponse(
        String id,
        String type,
        boolean read,
        @Schema(types = {"string", "null"}) String readAt,
        String createdAt,
        String actorId,
        String actorName,
        @Schema(types = {"string", "null"}) String actorAvatar,
        String postId,
        String postTitle,
        @Schema(types = {"string", "null"}) String commentId) {}
