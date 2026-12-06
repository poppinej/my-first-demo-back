package com.learn.app.auth.store;

/** 登录失败计数存储；按账号维度累计，成功登录后清零。 */
public interface LoginAttemptStore {

    LoginAttempt snapshot(String normalizedEmail);

    /** 记录一次失败；达到阈值时由实现设置锁定截止时刻。 */
    LoginAttempt recordFailure(String normalizedEmail);

    void reset(String normalizedEmail);
}
