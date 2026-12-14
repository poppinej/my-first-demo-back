package com.learn.app.dto;

import java.util.List;

/** 通知列表分页响应：{@code total} 只计接收人自己的通知，含已读与目标已失效的条目。 */
public record NotificationPageResponse(
        List<NotificationResponse> items, int page, int size, long total) {}
