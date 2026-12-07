package com.learn.app.auth.store;

import java.time.Instant;

/**
 * 一枚待确认的验证码。
 *
 * <p>明文永不入库：{@code codeHash} 是慢哈希结果。记录一经签发即不可变， 失败计数与替换都通过生成新记录完成，避免共享可变状态。
 *
 * @param email 规范化（trim + 小写）后的邮箱
 * @param codeHash 验证码的慢哈希
 * @param expiresAt 失效时刻
 * @param attemptsUsed 已消耗的校验次数
 * @param issuedAt 签发时刻，供重发冷却判定
 */
public record VerificationCodeRecord(
        String email, String codeHash, Instant expiresAt, int attemptsUsed, Instant issuedAt) {

    public VerificationCodeRecord {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("验证码记录必须有邮箱");
        }
        if (codeHash == null || codeHash.isBlank()) {
            throw new IllegalArgumentException("验证码记录必须有哈希");
        }
        if (expiresAt == null || issuedAt == null) {
            throw new IllegalArgumentException("验证码记录必须有签发与失效时刻");
        }
        if (attemptsUsed < 0) {
            throw new IllegalArgumentException("已消耗次数不能为负");
        }
    }

    /** 是否在给定时刻已过期。 */
    public boolean expiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }
}
