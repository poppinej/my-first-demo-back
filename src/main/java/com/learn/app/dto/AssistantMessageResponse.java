package com.learn.app.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 最近会话中的单条消息。
 *
 * <p>键集合恰为四项：{@code id}、{@code role}、{@code content}、{@code createdAt}；标识与时间均为字符串。
 */
@Schema(description = "最近会话中的单条消息：恰 id、role、content、createdAt 四项")
public record AssistantMessageResponse(String id, String role, String content, String createdAt) {}
