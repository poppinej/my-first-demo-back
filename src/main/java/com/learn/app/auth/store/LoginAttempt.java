package com.learn.app.auth.store;

import java.time.Instant;

/**
 * 账号维度的登录失败计数。
 *
 * @param failures 连续失败次数，成功后清零
 * @param lockedUntil 锁定截止时刻；未锁定时为 {@code null}
 */
public record LoginAttempt(int failures, Instant lockedUntil) {

    public static LoginAttempt empty() {
        return new LoginAttempt(0, null);
    }

    public boolean lockedAt(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }
}
