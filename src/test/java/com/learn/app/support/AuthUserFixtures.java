package com.learn.app.support;

import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 测试用账号样本：只填业务关心的字段，昵称本期恒为 null。
 *
 * <p>时间统一截到毫秒：库表时间列是 {@code DATETIME(3)}，不截会造出「样本值与库内回读值不相等」， 让「写入后再按 id 读回」这类断言在真实库上无故失败。
 */
public final class AuthUserFixtures {

    private AuthUserFixtures() {}

    public static AuthUser user(
            String id, String email, String passwordHash, UserStatus status, Instant createdAt) {
        Instant at = createdAt.truncatedTo(ChronoUnit.MILLIS);
        return new AuthUser(
                id,
                email,
                passwordHash,
                null,
                status,
                at,
                at,
                status == UserStatus.DELETED ? at : null);
    }

    public static AuthUser active(String id, String email, String passwordHash, Instant createdAt) {
        return user(id, email, passwordHash, UserStatus.ACTIVE, createdAt);
    }

    public static AuthUser unverified(
            String id, String email, String passwordHash, Instant createdAt) {
        return user(id, email, passwordHash, UserStatus.EMAIL_UNVERIFIED, createdAt);
    }

    public static AuthUser deleted(
            String id, String email, String passwordHash, Instant createdAt) {
        return user(id, email, passwordHash, UserStatus.DELETED, createdAt);
    }
}
