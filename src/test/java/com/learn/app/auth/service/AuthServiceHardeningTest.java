package com.learn.app.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.learn.app.auth.AuthProperties;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.InMemoryLoginAttemptStore;
import com.learn.app.auth.store.InMemoryRefreshTokenStore;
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

/** 评审修复的回归测试：注册耗时对齐、同秒改密使旧 token 失效。 */
class AuthServiceHardeningTest {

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
    private final PasswordService passwords = spy(new PasswordService());
    private AuthService service;

    @BeforeEach
    void setUp() {
        service =
                new AuthService(
                        users,
                        new InMemoryLoginAttemptStore(clock, properties),
                        new InMemoryRefreshTokenStore(),
                        passwords,
                        new TokenService(properties, clock),
                        properties,
                        clock,
                        new SnowflakeIdGenerator(clock, 0));
    }

    @Test
    @DisplayName("已存在邮箱的注册同样执行一次慢哈希，耗时与全新邮箱对齐")
    void existingEmailStillHashesOnce() {
        service.register(EMAIL, PASSWORD);

        service.register(EMAIL, "another-pass-1");

        verify(passwords, times(2)).hash(anyString());
    }

    @Test
    @DisplayName("同一秒内签发、但早于改密时刻的 token 不可用")
    void tokenIssuedBeforePasswordChangeInSameSecondIsRejected() {
        users.save(AuthUserFixtures.active("11", EMAIL, passwords.hash(PASSWORD), START));
        clock.advance(Duration.ofMillis(900));
        String token = currentUserTokenForTest();

        savePasswordChangedAt(START.plusMillis(500));

        BusinessException failure =
                catchThrowableOfType(() -> service.currentUser(token), BusinessException.class);

        assertThat(failure.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("改密之后整秒签发的 token 仍可用（边界不放宽）")
    void tokenIssuedAfterPasswordChangeSecondRemainsValid() {
        users.save(AuthUserFixtures.active("11", EMAIL, passwords.hash(PASSWORD), START));
        clock.advance(Duration.ofMillis(1500));
        String token = currentUserTokenForTest();

        savePasswordChangedAt(START.plusMillis(500));

        assertThat(service.currentUser(token).email()).isEqualTo(EMAIL);
    }

    /** 通过登录换取一枚真实 token：避免在测试里直接依赖 TokenService 的内部口径。 */
    private String currentUserTokenForTest() {
        return service.login(EMAIL, PASSWORD).accessToken();
    }

    private void savePasswordChangedAt(Instant changedAt) {
        AuthUser current = users.findByEmail(EMAIL).orElseThrow();
        users.save(
                new AuthUser(
                        current.id(),
                        current.email(),
                        current.passwordHash(),
                        current.nickname(),
                        current.status(),
                        current.createdAt(),
                        changedAt,
                        current.deletedAt()));
    }
}
