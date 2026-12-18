package com.learn.app.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** 最近会话响应：会话标识与按时间正序排列的最近消息（最多 50 条）。 */
@Schema(description = "最近会话响应：会话标识与按时间正序排列的最近消息（最多 50 条）")
public record AssistantConversationResponse(String id, List<AssistantMessageResponse> messages) {}
