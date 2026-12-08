package com.learn.app.auth.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.InMemoryUserStore;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.support.AuthUserFixtures;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-dev-seed：种子账号的收敛策略与幂等性。 */
class DevSeedAccountTest {

    private static final String EMAIL = "demo@example.com";
    private static final String PASSWORD = "Password123";
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private final InMemoryUserStore users = new InMemoryUserStore();
    private final PasswordService passwords = new PasswordService();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private DevSeedAccount seeder(String email, String password) {
        return new DevSeedAccount(
                users, passwords, clock, new DevSeedAccountProperties(email, password));
    }

    @Test
    @DisplayName("空库时创建一个可直接登录的 active 账号")
    void createsActiveAccountOnEmptyStore() {
        assertThat(seeder(EMAIL, PASSWORD).seed()).isTrue();

        AuthUser seeded = users.findByEmail(EMAIL).orElseThrow();
        assertThat(seeded.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(seeded.nickname()).isNull();
        assertThat(passwords.matches(PASSWORD, seeded.passwordHash())).isTrue();
        assertThat(seeded.createdAt()).isEqualTo(NOW);
        assertThat(seeded.passwordChangedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("新建种子账号的标识是十进制数字，可作帖子作者列")
    void seedIdIsDecimal() {
        seeder(EMAIL, PASSWORD).seed();

        String id = users.findByEmail(EMAIL).orElseThrow().id();

        // posts-api 的作者列是 BIGINT，服务层用 Long.parseLong(sub) 取作者；非十进制即 401。
        assertThatCode(() -> Long.parseLong(id)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("配置的邮箱先归一化再落库")
    void normalizesConfiguredEmail() {
        assertThat(seeder("  Demo@Example.COM ", PASSWORD).seed()).isTrue();

        assertThat(users.findByEmail(EMAIL)).isPresent();
    }

    @Test
    @DisplayName("已存在的 active 账号不改 id、不改口令、不写库")
    void keepsExistingActiveAccount() {
        String localHash = passwords.hash("LocalSecret1");
        users.createIfAbsent(
                AuthUserFixtures.active("42", EMAIL, localHash, NOW.minusSeconds(3600)));

        assertThat(seeder(EMAIL, PASSWORD).seed()).isFalse();

        AuthUser after = users.findByEmail(EMAIL).orElseThrow();
        assertThat(after.id()).isEqualTo("42");
        assertThat(after.passwordHash()).isEqualTo(localHash);
        assertThat(passwords.matches(PASSWORD, after.passwordHash())).isFalse();
        assertThat(after.createdAt()).isEqualTo(NOW.minusSeconds(3600));
    }

    @Test
    @DisplayName("未激活账号被提升为 active 并重置口令")
    void promotesUnverifiedAccount() {
        users.createIfAbsent(
                AuthUserFixtures.unverified(
                        "43", EMAIL, passwords.hash("OldPass123"), NOW.minusSeconds(60)));

        assertThat(seeder(EMAIL, PASSWORD).seed()).isTrue();

        AuthUser after = users.findByEmail(EMAIL).orElseThrow();
        assertThat(after.id()).isEqualTo("43");
        assertThat(after.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(passwords.matches(PASSWORD, after.passwordHash())).isTrue();
        assertThat(after.passwordChangedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("已注销账号被复活为 active")
    void revivesDeletedAccount() {
        users.createIfAbsent(
                AuthUserFixtures.deleted(
                        "44", EMAIL, passwords.hash("OldPass123"), NOW.minusSeconds(60)));

        assertThat(seeder(EMAIL, PASSWORD).seed()).isTrue();

        AuthUser after = users.findByEmail(EMAIL).orElseThrow();
        assertThat(after.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(after.deletedAt()).isNull();
        assertThat(passwords.matches(PASSWORD, after.passwordHash())).isTrue();
    }

    @Test
    @DisplayName("重复执行不会产生第二个账号")
    void isIdempotent() {
        seeder(EMAIL, PASSWORD).seed();
        String firstId = users.findByEmail(EMAIL).orElseThrow().id();

        assertThat(seeder(EMAIL, PASSWORD).seed()).isFalse();

        assertThat(users.findByEmail(EMAIL).orElseThrow().id()).isEqualTo(firstId);
    }
}
