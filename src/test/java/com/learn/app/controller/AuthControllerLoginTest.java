package com.learn.app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learn.app.auth.security.PasswordService;
import com.learn.app.auth.store.AuthUser;
import com.learn.app.auth.store.UserStore;
import com.learn.app.support.AuthUserFixtures;
import java.time.Instant;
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

/** 验收 auth-api：登录判定顺序、锁定、两枚 cookie 与失败同形。 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthControllerLoginTest {

    private static final String PASSWORD = "password123";
    private static final AtomicInteger IDS = new AtomicInteger(5000);

    @Autowired private MockMvc mockMvc;
    @Autowired private UserStore users;
    @Autowired private PasswordService passwords;

    private MvcResult login(String email, String password) throws Exception {
        return mockMvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(email, password)))
                .andReturn();
    }

    private String body(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private AuthUser seedActive(String email) {
        AuthUser user =
                AuthUserFixtures.active(
                        String.valueOf(IDS.incrementAndGet()),
                        email,
                        passwords.hash(PASSWORD),
                        Instant.now());
        users.save(user);
        return user;
    }

    private static List<String> cookies(MvcResult result) {
        return result.getResponse().getHeaders("Set-Cookie");
    }

    private static String cookieHeader(List<String> headers, String name) {
        return headers.stream()
                .filter(header -> header.startsWith(name + "="))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少 cookie: " + name));
    }

    private static String cookieValue(String header) {
        return header.substring(header.indexOf('=') + 1, header.indexOf(';'));
    }

    @Test
    @DisplayName("缺少密码优先返回 400 / 40000，且不下发 cookie")
    void missingPasswordIsInvalidParam() throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"email\":\"someone@example.com\"}"))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value(40000))
                        .andExpect(jsonPath("$.data.fields[0].field").value("password"))
                        .andReturn();

        assertThat(cookies(result)).isEmpty();
    }

    @Test
    @DisplayName("连续 5 次失败后第 6 次返回 423，data 仅含 1-900 的 retryAfterSeconds")
    void locksAfterFiveFailures() throws Exception {
        seedActive("lockout@example.com");

        for (int attempt = 1; attempt <= 5; attempt++) {
            mockMvc.perform(
                            post("/api/auth/login")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body("lockout@example.com", "wrong-password")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(40100));
        }

        MvcResult sixth =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body("lockout@example.com", PASSWORD)))
                        .andExpect(status().isLocked())
                        .andExpect(jsonPath("$.code").value(42300))
                        .andExpect(
                                jsonPath(
                                        "$.data.retryAfterSeconds",
                                        allOf(greaterThanOrEqualTo(1), lessThanOrEqualTo(900))))
                        .andExpect(jsonPath("$.data.*", hasSize(1)))
                        .andReturn();

        assertThat(cookies(sixth)).isEmpty();
    }

    @Test
    @DisplayName("登录成功下发两枚 cookie，属性正确且响应体不含 token")
    void successSetsTwoCookies() throws Exception {
        seedActive("welcome@example.com");

        MvcResult result =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body("welcome@example.com", PASSWORD)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.code").value(0))
                        .andExpect(jsonPath("$.code").isNumber())
                        .andReturn();

        List<String> headers = cookies(result);
        assertThat(headers).hasSize(2);

        String access = cookieHeader(headers, "auth_token");
        assertThat(access)
                .contains("Path=/;")
                .contains("Max-Age=900")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .doesNotContain("Secure");

        String refresh = cookieHeader(headers, "refresh_token");
        assertThat(refresh)
                .contains("Path=/api/auth/refresh")
                .contains("Max-Age=604800")
                .contains("HttpOnly")
                .contains("SameSite=Lax");

        String payload = result.getResponse().getContentAsString();
        assertThat(payload).doesNotContain(cookieValue(access));
        assertThat(payload).doesNotContain(cookieValue(refresh));
    }

    @Test
    @DisplayName("X-Forwarded-Proto 为 https 时两枚 cookie 带 Secure")
    void secureCookiesFollowForwardedProto() throws Exception {
        seedActive("secure@example.com");

        MockHttpServletRequestBuilder builder =
                post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("secure@example.com", PASSWORD))
                        .header("X-Forwarded-Proto", "https");
        MvcResult result = mockMvc.perform(builder).andExpect(status().isOk()).andReturn();

        List<String> headers = cookies(result);
        assertThat(cookieHeader(headers, "auth_token")).contains("Secure");
        assertThat(cookieHeader(headers, "refresh_token")).contains("Secure");
    }

    @Test
    @DisplayName("账号不存在与密码错误响应逐字节一致")
    void wrongPasswordAndUnknownEmailAreIdentical() throws Exception {
        seedActive("identical@example.com");

        MvcResult unknown = login("nobody-here@example.com", PASSWORD);
        MvcResult wrong = login("identical@example.com", "wrong-password");

        assertThat(unknown.getResponse().getStatus()).isEqualTo(401);
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknown.getResponse().getContentAsString())
                .isEqualTo(wrong.getResponse().getContentAsString())
                .contains("40100");
        assertThat(cookies(unknown)).isEmpty();
        assertThat(cookies(wrong)).isEmpty();
    }

    @Test
    @DisplayName("未验证账号密码正确返回 403，data 为 null 且不下发 cookie")
    void unverifiedAccountIsForbidden() throws Exception {
        users.save(
                AuthUserFixtures.unverified(
                        String.valueOf(IDS.incrementAndGet()),
                        "pending@example.com",
                        passwords.hash(PASSWORD),
                        Instant.now()));

        MvcResult result =
                mockMvc.perform(
                                post("/api/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(body("pending@example.com", PASSWORD)))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value(40300))
                        .andExpect(jsonPath("$.data").doesNotExist())
                        .andReturn();

        assertThat(cookies(result)).isEmpty();
    }
}
