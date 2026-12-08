package com.learn.app.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.learn.app.auth.AuthProperties;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.InMemoryLoginAttemptStore;
import com.learn.app.auth.store.InMemoryRefreshTokenStore;
import com.learn.app.auth.store.LoginAttempt;
import com.learn.app.common.BusinessException;
import com.learn.app.common.ErrorCode;
import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.support.AuthUserFixtures;
import com.learn.app.support.FakeUserStore;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-api：不存在邮箱与密码错误各执行一次等价校验，成功登录清零计数。 */
class AuthServiceLoginTest {

    private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");
    private static final String EMAIL = "someone@example.com";
    private static final String PASSWORD = "password123";

    private final MutableClock clock = new MutableClock(START);
    private final AuthProperties properties =
            new AuthProperties(
                    "unit-test-secret-at-least-32-bytes-long",
                    Duration.ofMinutes(15),
                    Duration.ofDays(7),
                    Duration.ofDays(7),
                    5,
                    Duration.ofMinutes(15));
    private final FakeUserStore users = new FakeUserStore();
    private final InMemoryLoginAttemptStore attempts =
            new InMemoryLoginAttemptStore(clock, properties);
    private final PasswordService passwords = spy(new PasswordService());
    private AuthService service;
    private AuthUser user;

    @BeforeEach
    void setUp() {
        service =
                new AuthService(
                        users,
                        attempts,
                        new InMemoryRefreshTokenStore(),
                        passwords,
                        new TokenService(properties, clock),
                        properties,
                        clock,
                        new SnowflakeIdGenerator(clock, 0));
        user = AuthUserFixtures.active("11", EMAIL, passwords.hash(PASSWORD), START);
        users.save(user);
    }

    @Test
    @DisplayName("账号不存在：执行一次哑校验，不查真实哈希，失败计数加一")
    void unknownEmailRunsSingleDummyCheck() {
        BusinessException failure =
                catchThrowableOfType(
                        () -> service.login("nobody@example.com", PASSWORD),
                        BusinessException.class);

        assertThat(failure.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
        verify(passwords, times(1)).verifyDummy(PASSWORD);
        verify(passwords, never()).matches(anyString(), anyString());
        assertThat(attempts.snapshot("nobody@example.com").failures()).isEqualTo(1);
    }

    @Test
    @DisplayName("密码错误：执行一次真实校验，不执行哑校验，失败计数加一")
    void wrongPasswordRunsSingleRealCheck() {
        BusinessException failure =
                catchThrowableOfType(
                        () -> service.login(EMAIL, "wrong-password"), BusinessException.class);

        assertThat(failure.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
        verify(passwords, times(1)).matches("wrong-password", user.passwordHash());
        verify(passwords, never()).verifyDummy(anyString());
        assertThat(attempts.snapshot(EMAIL).failures()).isEqualTo(1);
    }

    @Test
    @DisplayName("登录成功清零失败计数")
    void successResetsFailures() {
        attempts.recordFailure(EMAIL);
        attempts.recordFailure(EMAIL);

        service.login(EMAIL, PASSWORD);

        assertThat(attempts.snapshot(EMAIL)).isEqualTo(LoginAttempt.empty());
    }

    @Test
    @DisplayName("锁定未到期时优先返回锁定，不校验密码")
    void lockedAccountSkipsCredentialCheck() {
        for (int index = 0; index < 5; index++) {
            attempts.recordFailure(EMAIL);
        }

        BusinessException failure =
                catchThrowableOfType(() -> service.login(EMAIL, PASSWORD), BusinessException.class);

        assertThat(failure.errorCode()).isEqualTo(ErrorCode.LOCKED);
        verify(passwords, never()).matches(anyString(), anyString());
        verify(passwords, never()).verifyDummy(anyString());
    }
}
