package com.learn.app.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.auth.AuthProperties;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.InMemoryLoginAttemptStore;
import com.learn.app.auth.store.InMemoryRefreshTokenStore;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.config.SnowflakeIdGenerator;
import com.learn.app.support.AuthUserFixtures;
import com.learn.app.support.FakeUserStore;
import com.learn.app.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-api：超过 7 天仍未验证的账号在同邮箱注册时被软删除并重建。 */
class AuthServiceGraceTest {

    private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");
    private static final String EMAIL = "stale@example.com";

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
    private final PasswordService passwords = new PasswordService();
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
    @DisplayName("8 天前的未验证账号被替换为新账号")
    void replacesStaleUnverifiedAccount() {
        AuthUser stale =
                AuthUserFixtures.unverified(
                        "42",
                        EMAIL,
                        passwords.hash("password123"),
                        START.minus(Duration.ofDays(8)));
        users.save(stale);

        service.register(EMAIL, "brand-new-pass");

        AuthUser current = users.findByEmail(EMAIL).orElseThrow();
        assertThat(current.id()).isNotEqualTo("42");
        assertThat(current.status()).isEqualTo(UserStatus.EMAIL_UNVERIFIED);
        assertThat(current.createdAt()).isEqualTo(START);
        assertThat(passwords.matches("brand-new-pass", current.passwordHash())).isTrue();
        assertThat(users.findById("42")).isEmpty();
    }

    @Test
    @DisplayName("宽限期内的未验证账号不被替换")
    void keepsFreshUnverifiedAccount() {
        AuthUser fresh =
                AuthUserFixtures.unverified(
                        "43",
                        EMAIL,
                        passwords.hash("password123"),
                        START.minus(Duration.ofDays(6)));
        users.save(fresh);

        service.register(EMAIL, "brand-new-pass");

        assertThat(users.findByEmail(EMAIL).orElseThrow().id()).isEqualTo("43");
        assertThat(
                        passwords.matches(
                                "password123",
                                users.findByEmail(EMAIL).orElseThrow().passwordHash()))
                .isTrue();
    }
}
