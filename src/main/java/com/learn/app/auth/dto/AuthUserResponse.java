package com.learn.app.auth.dto;

/**
 * {@code GET /api/auth/me} 的响应对象。
 *
 * <p>键集合固定五项，不允许额外字段；{@code status} 用契约里的小写取值；{@code createdAt} 固定为 UTC ISO-8601 毫秒精度，避免前端解析时区差异。
 */
public record AuthUserResponse(
        String id, String email, String nickname, String status, String createdAt) {}
