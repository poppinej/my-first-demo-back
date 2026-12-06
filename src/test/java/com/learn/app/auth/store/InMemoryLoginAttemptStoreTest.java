package com.learn.app.auth.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.auth.AuthProperties;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-api：连续失败导致锁定，到期自动解除，成功清零。 */
class InMemoryLoginAttemptStoreTest {

    private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");
    private static final String EMAIL = "a@example.com";

    private final MutableClock clock = new MutableClock(START);
    private final AuthProperties properties =
            new AuthProperties(
                    "unit-test-secret-at-least-32-bytes-long",
                    Duration.ofMinutes(15),
                    Duration.ofDays(7),
                    Duration.ofDays(7),
                    5,
                    Duration.ofMinutes(15));
    private final InMemoryLoginAttemptStore store =
            new InMemoryLoginAttemptStore(clock, properties);

    @Test
    @DisplayName("连续 4 次失败仍不锁定")
    void fourFailuresDoNotLock() {
        for (int index = 0; index < 4; index++) {
            store.recordFailure(EMAIL);
        }

        LoginAttempt attempt = store.snapshot(EMAIL);
        assertThat(attempt.failures()).isEqualTo(4);
        assertThat(attempt.lockedAt(clock.instant())).isFalse();
    }

    @Test
    @DisplayName("第 5 次失败后锁定一个锁定时长")
    void fifthFailureLocks() {
        for (int index = 0; index < 5; index++) {
            store.recordFailure(EMAIL);
        }

        LoginAttempt attempt = store.snapshot(EMAIL);
        assertThat(attempt.failures()).isEqualTo(5);
        assertThat(attempt.lockedAt(clock.instant())).isTrue();
        assertThat(attempt.lockedUntil()).isEqualTo(START.plus(Duration.ofMinutes(15)));
    }

    @Test
    @DisplayName("锁定时长过后自动解除，并从零重新计数")
    void lockExpiresAndCounterRestarts() {
        for (int index = 0; index < 5; index++) {
            store.recordFailure(EMAIL);
        }
        clock.advance(Duration.ofMinutes(16));

        assertThat(store.snapshot(EMAIL).lockedAt(clock.instant())).isFalse();

        LoginAttempt afterExpiry = store.recordFailure(EMAIL);
        assertThat(afterExpiry.failures()).isEqualTo(1);
        assertThat(afterExpiry.lockedAt(clock.instant())).isFalse();
    }

    @Test
    @DisplayName("成功登录清除失败计数")
    void resetClearsFailures() {
        store.recordFailure(EMAIL);
        store.recordFailure(EMAIL);

        store.reset(EMAIL);

        assertThat(store.snapshot(EMAIL)).isEqualTo(LoginAttempt.empty());
    }
}
