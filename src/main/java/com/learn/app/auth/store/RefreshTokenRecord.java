package com.learn.app.auth.store;

import java.time.Instant;

/**
 * refresh token 记录；键是原文的 SHA-256 十六进制，原文永不入存储。
 *
 * @param tokenHash 令牌哈希，作为存储键
 * @param familyId 轮换链标识，重放时整链撤销
 * @param revokedAt 撤销时刻；未撤销时为 {@code null}
 * @param replacedBy 由本令牌轮换出的下一个令牌哈希；未轮换时为 {@code null}
 */
public record RefreshTokenRecord(
        String tokenHash,
        String userId,
        String familyId,
        Instant issuedAt,
        Instant expiresAt,
        Instant revokedAt,
        String replacedBy) {

    public boolean usableAt(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }

    public RefreshTokenRecord revoked(Instant at) {
        return new RefreshTokenRecord(
                tokenHash, userId, familyId, issuedAt, expiresAt, at, replacedBy);
    }

    public RefreshTokenRecord replaced(Instant at, String successorHash) {
        return new RefreshTokenRecord(
                tokenHash, userId, familyId, issuedAt, expiresAt, at, successorHash);
    }
}
