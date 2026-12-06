package com.learn.app.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-api：密码只存慢哈希，首尾空格参与校验。 */
class PasswordServiceTest {

    private final PasswordService service = new PasswordService();

    @Test
    @DisplayName("正确密码通过校验，且存储值不是明文")
    void matchesCorrectPassword() {
        String hash = service.hash("s3cret-pw");

        assertThat(hash).isNotEqualTo("s3cret-pw");
        assertThat(service.matches("s3cret-pw", hash)).isTrue();
    }

    @Test
    @DisplayName("错误密码不通过校验")
    void rejectsWrongPassword() {
        String hash = service.hash("s3cret-pw");

        assertThat(service.matches("s3cret-pW", hash)).isFalse();
    }

    @Test
    @DisplayName("首尾空格参与校验，不做 trim")
    void whitespaceIsSignificant() {
        String hash = service.hash(" s3cret-pw ");

        assertThat(service.matches("s3cret-pw", hash)).isFalse();
        assertThat(service.matches(" s3cret-pw ", hash)).isTrue();
    }

    @Test
    @DisplayName("同一明文两次哈希不同（加盐），但都能校验通过")
    void hashesAreSalted() {
        String first = service.hash("s3cret-pw");
        String second = service.hash("s3cret-pw");

        assertThat(first).isNotEqualTo(second);
        assertThat(service.matches("s3cret-pw", first)).isTrue();
        assertThat(service.matches("s3cret-pw", second)).isTrue();
    }

    @Test
    @DisplayName("哑哈希永不通过，供账号不存在时执行一次等价校验")
    void dummyNeverMatches() {
        assertThat(service.verifyDummy("s3cret-pw")).isFalse();
        assertThat(service.verifyDummy("")).isFalse();
    }

    @Test
    @DisplayName("超过 72 字节但字符数合法的 Unicode 口令可哈希并校验")
    void handlesMultibytePasswordBeyondLegacyByteLimit() {
        // 25 个字符、73 字节：按字符计在 8-64 内，按字节计超过 BCrypt 的上限。
        String raw = "密".repeat(24) + "a";

        String hash = service.hash(raw);

        assertThat(service.matches(raw, hash)).isTrue();
        assertThat(service.matches(raw + "x", hash)).isFalse();
    }
}
