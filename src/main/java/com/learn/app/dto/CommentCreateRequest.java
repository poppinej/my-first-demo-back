package com.learn.app.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 发表评论的请求体：{@code content} 原样存储，只判空与长度；{@code parentCommentId} 为空表示顶层评论。
 *
 * <p>{@code parentCommentId} 用 {@code String}：评论标识在响应里是字符串，前端原样回传即可；声明为数值会在 64
 * 位标识上丢精度。父评论是否存在、是否顶层由 service 判定。
 */
public record CommentCreateRequest(
        @NotBlank(message = "评论正文不能为空") @Size(max = 2000, message = "评论正文不超过 2000 字符")
                String content,
        @Pattern(regexp = "\\d{1,19}", message = "父评论标识格式不正确") String parentCommentId) {}
