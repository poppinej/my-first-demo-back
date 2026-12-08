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

/** 验收 auth-api：注册三条路径都不建第二个账号，也不覆盖原密码。 */
class AuthServiceRegisterTest {

    private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");
    private static final String EMAIL = "someone@example.com";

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
    @DisplayName("全新邮箱注册后创建未验证账号")
    void createsUnverifiedAccount() {
        service.register(EMAIL, "password123");

        AuthUser created = users.findByEmail(EMAIL).orElseThrow();
        assertThat(created.status()).isEqualTo(UserStatus.EMAIL_UNVERIFIED);
        assertThat(created.createdAt()).isEqualTo(START);
        assertThat(created.passwordHash()).isNotEqualTo("password123");
        assertThat(created.id()).matches("\\d+");
    }

    @Test
    @DisplayName("已注册邮箱不被覆盖，原密码仍有效")
    void keepsOriginalAccount() {
        service.register(EMAIL, "password123");
        AuthUser first = users.findByEmail(EMAIL).orElseThrow();

        service.register(EMAIL, "another-pass-1");

        AuthUser after = users.findByEmail(EMAIL).orElseThrow();
        assertThat(after.id()).isEqualTo(first.id());
        assertThat(passwords.matches("password123", after.passwordHash())).isTrue();
        assertThat(passwords.matches("another-pass-1", after.passwordHash())).isFalse();
    }

    @Test
    @DisplayName("已注销邮箱不建号")
    void doesNotRecreateDeletedAccount() {
        users.save(AuthUserFixtures.deleted("7", EMAIL, passwords.hash("password123"), START));

        service.register(EMAIL, "password123");

        assertThat(users.findByEmail(EMAIL).orElseThrow().status()).isEqualTo(UserStatus.DELETED);
        assertThat(users.findByEmail(EMAIL).orElseThrow().id()).isEqualTo("7");
    }

    @Test
    @DisplayName("邮箱按 trim + 小写归一后判断唯一性")
    void normalizesEmailBeforeUniqueness() {
        service.register("  Someone@Example.com  ", "password123");

        assertThat(users.findByEmail(EMAIL)).isPresent();
        service.register("SOMEONE@example.COM", "another-pass-1");
        assertThat(users.findByEmail(EMAIL).orElseThrow().id()).matches("\\d+");
        assertThat(
                        passwords.matches(
                                "password123",
                                users.findByEmail(EMAIL).orElseThrow().passwordHash()))
                .isTrue();
    }
}
