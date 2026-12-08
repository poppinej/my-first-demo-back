package com.learn.app.auth.dev;

import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

/**
 * 把配置里的种子账号收敛到「可登录」状态。
 *
 * <p>三种既有状态分别处理：不存在则创建；已激活则完全不动（不覆盖本地改过的口令）； 未激活则连口令一起重置——原账号来源未知，只有重置才能兑现「dev 账号一定可登录」。 状态变更同时把
 * {@code passwordChangedAt} 前推，让此前签发的 access token 失效。
 */
public class DevSeedAccount {

    /**
     * 种子账号的固定 id：仅 dev 可见，但必须与运行时标识同形（十进制 BIGINT）。
     *
     * <p>posts-api 用 {@code Long.parseLong(sub)} 取作者，非十进制凭证会在写端点被判为未认证；取值远离注册序列（从 1 递增），避免与真实账号撞号。
     */
    static final String SEED_ID = "1000000000000000001";

    private final UserStore users;
    private final PasswordService passwords;
    private final Clock clock;
    private final DevSeedAccountProperties properties;

    public DevSeedAccount(
            UserStore users,
            PasswordService passwords,
            Clock clock,
            DevSeedAccountProperties properties) {
        this.users = users;
        this.passwords = passwords;
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * 执行一次收敛。
     *
     * @return {@code true} 表示本次启动写过存储；{@code false} 表示账号已激活、无需改动
     */
    public boolean seed() {
        String email = email();
        Instant now = clock.instant();

        AuthUser existing = users.findByEmail(email).orElse(null);
        if (existing == null) {
            users.createIfAbsent(activated(SEED_ID, email, now, now));
            return true;
        }
        if (existing.status() == UserStatus.ACTIVE) {
            return false;
        }
        users.save(activated(existing.id(), email, existing.createdAt(), now));
        return true;
    }

    /** 归一后的种子邮箱，供日志使用。 */
    public String email() {
        return properties.email().trim().toLowerCase(Locale.ROOT);
    }

    private AuthUser activated(String id, String email, Instant createdAt, Instant changedAt) {
        return new AuthUser(
                id,
                email,
                passwords.hash(properties.password()),
                null,
                UserStatus.ACTIVE,
                createdAt,
                changedAt,
                null);
    }
}
