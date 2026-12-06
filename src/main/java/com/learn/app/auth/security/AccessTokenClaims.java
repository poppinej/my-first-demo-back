package com.learn.app.auth.security;

import java.time.Instant;

/**
 * 校验通过的 access token 声明。
 *
 * <p>账号状态不在这里：状态每次请求按 {@code sub} 从存储读取。
 */
public record AccessTokenClaims(String subject, Instant issuedAt, Instant expiresAt) {}
