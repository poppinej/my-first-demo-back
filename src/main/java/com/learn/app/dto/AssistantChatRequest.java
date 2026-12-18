package com.learn.app.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * 助手聊天请求体：{@code {conversationId?, content}}。
 *
 * <p>{@code conversationId} 声明为 {@code String}：非法值（负数、非数字、溢出）必须以 {@code field=conversationId}
 * 的字段级错误返回 400，十进制口径统一在 service 校验；若声明为数字类型，Jackson 会在绑定阶段抛出通用不可读错误，拿不到 {@code data.fields}。
 *
 * <p>{@code content} 的空白判定由 {@code @NotBlank} 在参数解析阶段完成；「trim 后不超过 500 字符」的口径由 service
 * 校验（{@code @Size} 只能对原串计数）。
 */
@Schema(description = "助手聊天请求体：省略或 null 的 conversationId 表示新建会话")
public record AssistantChatRequest(
        String conversationId, @NotBlank(message = "消息不能为空") String content) {}
