package com.learn.app.support;

import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import java.time.Instant;

/** 测试用账号样本：只填业务关心的字段，昵称本期恒为 null。 */
public final class AuthUserFixtures {

    private AuthUserFixtures() {}

    public static AuthUser user(
            String id, String email, String passwordHash, UserStatus status, Instant createdAt) {
        return new AuthUser(
                id,
                email,
                passwordHash,
                null,
                status,
                createdAt,
                createdAt,
                status == UserStatus.DELETED ? createdAt : null);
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
