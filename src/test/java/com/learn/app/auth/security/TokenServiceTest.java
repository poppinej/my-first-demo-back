package com.learn.app.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.learn.app.auth.AuthProperties;
import com.learn.app.support.MutableClock;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 验收 auth-api：载荷只含 sub/iat/exp，四类坏输入同判非法。 */
class TokenServiceTest {

    private static final Instant START = Instant.parse("2026-12-04T00:00:00Z");
    private static final String SECRET = "unit-test-secret-at-least-32-bytes-long";

    private final MutableClock clock = new MutableClock(START);
    private final AuthProperties properties =
            new AuthProperties(
                    SECRET,
                    Duration.ofMinutes(15),
                    Duration.ofDays(7),
                    Duration.ofDays(7),
                    5,
                    Duration.ofMinutes(15));
    private final TokenService service = new TokenService(properties, clock);

    @Test
    @DisplayName("载荷恰为 sub/iat/exp 三项，过期时刻取 access TTL")
    void claimsAreExactlySubIatExp() throws Exception {
        String token = service.issue("user-1");

        JWTClaimsSet claims = SignedJWT.parse(token).getJWTClaimsSet();
        assertThat(claims.getClaims().keySet()).containsExactlyInAnyOrder("sub", "iat", "exp");
        assertThat(claims.getSubject()).isEqualTo("user-1");
        assertThat(claims.getIssueTime().toInstant()).isEqualTo(START);
        assertThat(claims.getExpirationTime().toInstant()).isEqualTo(START.plusSeconds(900));
    }

    @Test
    @DisplayName("有效令牌返回主体与签发时刻")
    void validTokenYieldsClaims() {
        String token = service.issue("user-1");

        assertThat(service.verify(token))
                .hasValueSatisfying(
                        claims -> {
                            assertThat(claims.subject()).isEqualTo("user-1");
                            assertThat(claims.issuedAt()).isEqualTo(START);
                        });
    }

    @Test
    @DisplayName("过期令牌判非法")
    void expiredTokenRejected() {
        String token = service.issue("user-1");
        clock.advance(Duration.ofMinutes(16));

        assertThat(service.verify(token)).isEmpty();
    }

    @Test
    @DisplayName("签名被篡改判非法")
    void tamperedSignatureRejected() {
        String token = service.issue("user-1");
        String replacement = token.endsWith("A") ? "BB" : "AA";
        String tampered = token.substring(0, token.length() - 2) + replacement;

        assertThat(tampered).isNotEqualTo(token);
        assertThat(service.verify(tampered)).isEmpty();
    }

    @Test
    @DisplayName("算法头改成 none 判非法")
    void algNoneRejected() throws Exception {
        String token = service.issue("user-1");
        String payload =
                Base64URL.encode(SignedJWT.parse(token).getJWTClaimsSet().toJSONObject().toString())
                        .toString();
        String unsigned = Base64URL.encode("{\"alg\":\"none\"}") + "." + payload + ".";

        assertThat(service.verify(unsigned)).isEmpty();
    }

    @Test
    @DisplayName("空串、null 与残缺串判非法")
    void blankAndMalformedRejected() {
        assertThat(service.verify(null)).isEmpty();
        assertThat(service.verify("")).isEmpty();
        assertThat(service.verify("not-a-jwt")).isEmpty();
    }
}
