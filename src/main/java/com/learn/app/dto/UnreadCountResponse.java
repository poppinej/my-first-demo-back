package com.learn.app.dto;

/** 未读计数：单条标读与计数端点共用同一形状，无未读时为 0。 */
public record UnreadCountResponse(long unreadCount) {}
