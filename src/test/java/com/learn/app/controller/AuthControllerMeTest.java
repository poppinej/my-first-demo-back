package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learn.app.auth.AuthProperties;
import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.security.TokenService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStatus;
import com.learn.app.auth.store.UserStore;
import com.learn.app.support.AuthCookieHeaders;
import com.learn.app.support.AuthUserFixtures;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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

/** 验收 auth-api：用户对象字段白名单、401 只清 access、四类坏 token 同形。 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerMeTest {

    private static final String PASSWORD = "password123";
    private static final AtomicInteger IDS = new AtomicInteger(9000);

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;
    @Autowired private TokenService tokens;
    @Autowired private AuthProperties properties;

    private AuthUser seed(String email, UserStatus status) {
        // 账号在签发 token 之前就已存在：passwordChangedAt 必须早于 token 的 iat（秒级），
        // 否则「失败关闭」的同秒比较会把刚签发的 token 判为改密前签发。
        AuthUser user =
                AuthUserFixtures.user(
                        String.valueOf(IDS.incrementAndGet()),
                        email,
                        passwords.hash(PASSWORD),
                        status,
                        Instant.now().minusSeconds(60));
        users.save(user);
        return user;
    }

    private MvcResult me(String accessToken) throws Exception {
        MockHttpServletRequestBuilder builder = get("/api/auth/me");
        if (accessToken != null) {
            builder.cookie(new Cookie("auth_token", accessToken));
        }
        return mockMvc.perform(builder).andReturn();
    }

    private static List<String> cookies(MvcResult result) {
        return result.getResponse().getHeaders("Set-Cookie");
    }

    private String expiredToken(String subject) throws Exception {
        JWTClaimsSet claims =
                new JWTClaimsSet.Builder()
                        .subject(subject)
                        .issueTime(Date.from(Instant.now().minusSeconds(3600)))
                        .expirationTime(Date.from(Instant.now().minusSeconds(1800)))
                        .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(properties.jwtSecret().getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private String algNoneToken(String subject) throws Exception {
        String payload =
                Base64URL.encode(
                                new JWTClaimsSet.Builder()
                                        .subject(subject)
                                        .expirationTime(Date.from(Instant.now().plusSeconds(900)))
                                        .build()
                                        .toJSONObject()
                                        .toString())
                        .toString();
        return Base64URL.encode("{\"alg\":\"none\"}") + "." + payload + ".";
    }

    @Test
    @DisplayName("有效 token 返回五项白名单字段，id 为数字字符串、createdAt 为毫秒精度 UTC")
    void returnsWhitelistedUserObject() throws Exception {
        AuthUser user = seed("whitelist@example.com", UserStatus.ACTIVE);

        MvcResult result =
                mockMvc.perform(
                                get("/api/auth/me")
                                        .cookie(new Cookie("auth_token", tokens.issue(user.id())))
                                        .contentType(MediaType.APPLICATION_JSON))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(0))
                        .andReturn();

        JsonNode data =
                new ObjectMapper().readTree(result.getResponse().getContentAsString()).get("data");
        Set<String> keys = new HashSet<>();
        data.fieldNames().forEachRemaining(keys::add);

        assertThat(keys)
                .containsExactlyInAnyOrder("id", "email", "nickname", "status", "createdAt");
        assertThat(data.get("id").isTextual()).isTrue();
        assertThat(data.get("id").asText()).matches("\\d+");
        assertThat(data.get("email").asText()).isEqualTo("whitelist@example.com");
        assertThat(data.get("nickname").isNull()).isTrue();
        assertThat(data.get("status").asText()).isEqualTo("active");
        assertThat(data.get("createdAt").asText())
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
    }

    @Test
    @DisplayName("凭证无效时 401 只清除 auth_token")
    void invalidAccessClearsOnlyAccessCookie() throws Exception {
        MvcResult result = me(null);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
        List<String> headers = cookies(result);
        assertThat(headers).hasSize(1);
        assertThat(AuthCookieHeaders.isClearing(AuthCookieHeaders.header(headers, "auth_token")))
                .isTrue();
        assertThat(AuthCookieHeaders.contains(headers, "refresh_token")).isFalse();
    }

    @Test
    @DisplayName("缺失 / 格式错误 / 过期 / alg=none 四种坏 token 响应逐字节一致")
    void fourInvalidTokenFormsShareOneResponse() throws Exception {
        AuthUser user = seed("forms@example.com", UserStatus.ACTIVE);

        List<MvcResult> failures =
                List.of(
                        me(null),
                        me("not-a-jwt"),
                        me(expiredToken(user.id())),
                        me(algNoneToken(user.id())));

        String firstBody = failures.get(0).getResponse().getContentAsString();
        for (MvcResult failure : failures) {
            assertThat(failure.getResponse().getStatus()).isEqualTo(401);
            assertThat(failure.getResponse().getContentAsString()).isEqualTo(firstBody);
        }
    }

    @Test
    @DisplayName("非 active 状态：未验证 403、锁定 423、已注销 401")
    void nonActiveStatusesMapCorrectly() throws Exception {
        AuthUser unverified = seed("me-pending@example.com", UserStatus.EMAIL_UNVERIFIED);
        AuthUser locked = seed("me-locked@example.com", UserStatus.LOCKED);
        AuthUser deleted = seed("me-gone@example.com", UserStatus.DELETED);

        mockMvc.perform(
                        get("/api/auth/me")
                                .cookie(new Cookie("auth_token", tokens.issue(unverified.id()))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40300))
                .andExpect(jsonPath("$.data").doesNotExist());

        mockMvc.perform(
                        get("/api/auth/me")
                                .cookie(new Cookie("auth_token", tokens.issue(locked.id()))))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value(42300))
                .andExpect(
                        jsonPath(
                                "$.data.retryAfterSeconds",
                                allOf(greaterThanOrEqualTo(1), lessThanOrEqualTo(900))));

        MvcResult deletedResult = me(tokens.issue(deleted.id()));
        MvcResult unknownResult = me("not-a-jwt");
        assertThat(deletedResult.getResponse().getStatus()).isEqualTo(401);
        assertThat(deletedResult.getResponse().getStatus())
                .isEqualTo(unknownResult.getResponse().getStatus());
        assertThat(deletedResult.getResponse().getContentAsString())
                .isEqualTo(unknownResult.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("密码变更后，先前签发的 token 失效")
    void tokenIssuedBeforePasswordChangeIsRejected() throws Exception {
        AuthUser user = seed("changed@example.com", UserStatus.ACTIVE);
        String token = tokens.issue(user.id());

        users.save(
                new AuthUser(
                        user.id(),
                        user.email(),
                        user.passwordHash(),
                        user.nickname(),
                        UserStatus.ACTIVE,
                        user.createdAt(),
                        Instant.now().plusSeconds(60),
                        null));

        MvcResult result = me(token);

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentAsString()).contains("\"code\":40100");
    }
}
