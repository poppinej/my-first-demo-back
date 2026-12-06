package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.learn.app.auth.AuthProperties;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.RefreshTokenRecord;
import com.learn.app.auth.store.RefreshTokenStore;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.support.AuthCookieHeaders;
import com.learn.app.support.AuthUserFixtures;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 验收 auth-api：续期轮换、五种失败同形、重放撤销整族。 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerRefreshTest {

    private static final String PASSWORD = "password123";
    private static final AtomicInteger IDS = new AtomicInteger(7000);

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private RefreshTokenStore refreshTokens;
    @Autowired private PasswordService passwords;
    @Autowired private AuthProperties properties;

    private AuthUser seed(String email, UserStatus status) {
        AuthUser user =
                AuthUserFixtures.user(
                        String.valueOf(IDS.incrementAndGet()),
                        email,
                        passwords.hash(PASSWORD),
                        status,
                        Instant.now());
        users.save(user);
        return user;
    }

    private MvcResult login(String email) throws Exception {
        return mockMvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\""
                                                + email
                                                + "\",\"password\":\""
                                                + PASSWORD
                                                + "\"}"))
                .andReturn();
    }

    private MvcResult refresh(String rawRefresh) throws Exception {
        MockHttpServletRequestBuilder builder = post("/api/auth/refresh");
        if (rawRefresh != null) {
            builder.cookie(new Cookie("refresh_token", rawRefresh));
        }
        return mockMvc.perform(builder).andReturn();
    }

    private static List<String> cookies(MvcResult result) {
        return result.getResponse().getHeaders("Set-Cookie");
    }

    private static String refreshValue(MvcResult result) {
        return AuthCookieHeaders.value(AuthCookieHeaders.header(cookies(result), "refresh_token"));
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void seedRefresh(
            String raw, AuthUser owner, Instant issuedAt, Instant expiresAt, Instant revokedAt) {
        refreshTokens.store(
                new RefreshTokenRecord(
                        sha256(raw),
                        owner.id(),
                        "family-" + owner.id(),
                        issuedAt,
                        expiresAt,
                        revokedAt,
                        null));
    }

    @Test
    @DisplayName("续期换新：旧 refresh 立即失效，重放会撤销整族")
    void rotatesAndRevokesFamilyOnReplay() throws Exception {
        seed("rotate@example.com", UserStatus.ACTIVE);
        String oldRefresh = refreshValue(login("rotate@example.com"));

        MvcResult rotated = refresh(oldRefresh);
        assertThat(rotated.getResponse().getStatus()).isEqualTo(200);
        assertThat(rotated.getResponse().getContentAsString())
                .contains("\"code\":0")
                .doesNotContain(oldRefresh);
        assertThat(cookies(rotated)).hasSize(2);
        String newRefresh = refreshValue(rotated);
        assertThat(newRefresh).isNotEqualTo(oldRefresh);

        MvcResult replay = refresh(oldRefresh);
        assertThat(replay.getResponse().getStatus()).isEqualTo(401);
        assertThat(replay.getResponse().getContentAsString()).contains("\"code\":40100");
        List<String> clearing = cookies(replay);
        assertThat(clearing).hasSize(2);
        assertThat(AuthCookieHeaders.isClearing(AuthCookieHeaders.header(clearing, "auth_token")))
                .isTrue();
        assertThat(
                        AuthCookieHeaders.isClearing(
                                AuthCookieHeaders.header(clearing, "refresh_token")))
                .isTrue();

        assertThat(refresh(newRefresh).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("缺少 refresh：401 / 40100 并同时清除两枚 cookie")
    void missingRefreshClearsBothCookies() throws Exception {
        MvcResult result = refresh(null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
        assertThat(cookies(result)).hasSize(2);
        assertThat(AuthCookieHeaders.contains(cookies(result), "auth_token")).isTrue();
        assertThat(AuthCookieHeaders.contains(cookies(result), "refresh_token")).isTrue();
    }

    @Test
    @DisplayName("缺失 / 格式错误 / 过期 / 已被轮换 / 账号已注销五种失败响应一致")
    void fiveFailureKindsShareIdenticalResponse() throws Exception {
        seed("shared@example.com", UserStatus.ACTIVE);
        String rotatedAway = refreshValue(login("shared@example.com"));
        refresh(rotatedAway);

        AuthUser expiredOwner = seed("expired@example.com", UserStatus.ACTIVE);
        seedRefresh(
                "expired-raw",
                expiredOwner,
                Instant.now().minus(Duration.ofDays(8)),
                Instant.now().minus(Duration.ofDays(1)),
                null);

        AuthUser deletedOwner = seed("gone@example.com", UserStatus.DELETED);
        seedRefresh(
                "gone-raw",
                deletedOwner,
                Instant.now(),
                Instant.now().plus(Duration.ofDays(7)),
                null);

        List<MvcResult> failures =
                List.of(
                        refresh(null),
                        refresh("not-a-token"),
                        refresh("expired-raw"),
                        refresh(rotatedAway),
                        refresh("gone-raw"));

        String firstBody = failures.get(0).getResponse().getContentAsString();
        for (MvcResult failure : failures) {
            assertThat(failure.getResponse().getStatus()).isEqualTo(401);
            assertThat(failure.getResponse().getContentAsString()).isEqualTo(firstBody);
        }
    }

    @Test
    @DisplayName("locked 与 email_unverified 账号照常续期，不返回 423 或 403")
    void lockedAndUnverifiedAccountsStillRefresh() throws Exception {
        AuthUser locked = seed("locked@example.com", UserStatus.LOCKED);
        seedRefresh(
                "locked-raw", locked, Instant.now(), Instant.now().plus(Duration.ofDays(7)), null);
        AuthUser unverified = seed("pending@example.com", UserStatus.EMAIL_UNVERIFIED);
        seedRefresh(
                "pending-raw",
                unverified,
                Instant.now(),
                Instant.now().plus(Duration.ofDays(7)),
                null);

        MvcResult lockedResult = refresh("locked-raw");
        MvcResult unverifiedResult = refresh("pending-raw");

        assertThat(lockedResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(lockedResult.getResponse().getContentAsString()).contains("\"code\":0");
        assertThat(cookies(lockedResult)).hasSize(2);
        assertThat(unverifiedResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(unverifiedResult.getResponse().getContentAsString()).contains("\"code\":0");
    }

    @Test
    @DisplayName("续期 cookie 的 Max-Age 与 Path 沿用登录口径")
    void rotatedCookiesKeepAttributes() throws Exception {
        seed("attributes@example.com", UserStatus.ACTIVE);
        String raw = refreshValue(login("attributes@example.com"));

        MvcResult rotated = refresh(raw);

        List<String> headers = cookies(rotated);
        assertThat(AuthCookieHeaders.header(headers, "auth_token"))
                .contains("Path=/;")
                .contains("Max-Age=900")
                .doesNotContain("Secure");
        assertThat(AuthCookieHeaders.header(headers, "refresh_token"))
                .contains("Path=/api/auth/refresh")
                .contains("Max-Age=604800");
        assertThat(properties.refreshTtl()).isEqualTo(Duration.ofDays(7));
    }
}
