package com.learn.app.auth.store;

import com.learn.app.auth.AuthProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 进程内登录失败计数。
 *
 * <p>计数与锁定状态都按规范化邮箱维护；锁定期满后下一次失败从 0 重新累计。 时间来自注入的 {@link Clock}，以便测试直接推进。
 */
@Component
public class InMemoryLoginAttemptStore implements LoginAttemptStore {

    private final ConcurrentHashMap<String, LoginAttempt> attempts = new ConcurrentHashMap<>();
    private final Clock clock;
    private final AuthProperties properties;

    public InMemoryLoginAttemptStore(Clock clock, AuthProperties properties) {
        this.clock = clock;
        this.properties = properties;
    }

    @Override
    public LoginAttempt snapshot(String normalizedEmail) {
        return attempts.getOrDefault(normalizedEmail, LoginAttempt.empty());
    }

    @Override
    public LoginAttempt recordFailure(String normalizedEmail) {
        Instant now = clock.instant();
        return attempts.compute(
                normalizedEmail,
                (email, current) -> {
                    LoginAttempt base = current == null ? LoginAttempt.empty() : current;
                    boolean expiredLock = base.lockedUntil() != null && !base.lockedAt(now);
                    int failures = expiredLock ? 0 : base.failures();
                    int next = failures + 1;
                    Instant lockedUntil =
                            next >= properties.lockThreshold()
                                    ? now.plus(properties.lockDuration())
                                    : null;
                    return new LoginAttempt(next, lockedUntil);
                });
    }

    @Override
    public void reset(String normalizedEmail) {
        attempts.remove(normalizedEmail);
    }
}
