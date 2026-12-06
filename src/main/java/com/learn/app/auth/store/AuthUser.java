package com.learn.app.auth.store;

import java.time.Instant;

/**
 * 账号领域对象。
 *
 * <p>邮箱一律是已规范化的形式（trim + 小写）；{@code id} 是雪花 id 的字符串形式，直接用于对外响应。
 *
 * @param passwordHash 慢哈希结果，永不为明文
 * @param nickname 本期恒为 {@code null}，占位以匹配响应字段白名单
 * @param passwordChangedAt 改密时刻，本期等于注册时刻，用于旧 token 失效判定
 * @param deletedAt 软删除时刻，未删除时为 {@code null}
 */
public record AuthUser(
        String id,
        String email,
        String passwordHash,
        String nickname,
        UserStatus status,
        Instant createdAt,
        Instant passwordChangedAt,
        Instant deletedAt) {

    /** 状态迁移：只改状态与删除时刻，其余字段保持不变。 */
    public AuthUser withStatus(UserStatus next, Instant at) {
        return new AuthUser(
                id,
                email,
                passwordHash,
                nickname,
                next,
                createdAt,
                passwordChangedAt,
                next == UserStatus.DELETED ? at : null);
    }
}
