package com.learn.app.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.learn.app.auth.AuthProperties;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.InMemoryLoginAttemptStore;
import com.learn.app.auth.store.InMemoryRefreshTokenStore;
import com.learn.app.auth.store.UserStatus;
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

/** 验收 auth-api：登出任一凭证状态都不拒绝，并撤销该 refresh 所属轮换链。 */
class AuthServiceLogoutTest {

    private static final Instant START = Instant.parse("2026-12-06T00:00:00Z");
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
    private final InMemoryRefreshTokenStore refreshTokens = new InMemoryRefreshTokenStore();
    private final PasswordService passwords = new PasswordService();
    private AuthService service;

    @BeforeEach
    void setUp() {
        service =
                new AuthService(
                        users,
                        new InMemoryLoginAttemptStore(clock, properties),
                        refreshTokens,
                        passwords,
                        new TokenService(properties, clock),
                        properties,
                        clock,
                        new SnowflakeIdGenerator(clock, 0));
        users.save(AuthUserFixtures.active("21", EMAIL, passwords.hash(PASSWORD), START));
    }

    @Test
    @DisplayName("携带有效 refresh 登出后，该轮换链不再可用")
    void revokesRefreshFamily() {
        AuthService.IssuedTokens issued = service.login(EMAIL, PASSWORD);

        service.logout(issued.refreshToken());

        BusinessException failure =
                catchThrowableOfType(
                        () -> service.refresh(issued.refreshToken()), BusinessException.class);
        assertThat(failure).as("登出后 refresh 必须失败").isNotNull();
        assertThat(failure.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("空与未知 refresh 登出不抛异常")
    void toleratesMissingOrUnknownToken() {
        assertThatCode(() -> service.logout(null)).doesNotThrowAnyException();
        assertThatCode(() -> service.logout("  ")).doesNotThrowAnyException();
        assertThatCode(() -> service.logout("not-a-token")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("锁定账号也能登出并撤销其 refresh")
    void lockedAccountCanLogout() {
        AuthService.IssuedTokens issued = service.login(EMAIL, PASSWORD);
        AuthUser active = users.findByEmail(EMAIL).orElseThrow();
        users.save(active.withStatus(UserStatus.LOCKED, START));

        assertThatCode(() -> service.logout(issued.refreshToken())).doesNotThrowAnyException();

        BusinessException failure =
                catchThrowableOfType(
                        () -> service.refresh(issued.refreshToken()), BusinessException.class);
        assertThat(failure).isNotNull();
        assertThat(failure.errorCode()).isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}
